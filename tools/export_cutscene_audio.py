#!/usr/bin/env python3
"""Synthesize local Russian performances for the Android story timeline."""
from argparse import ArgumentParser
from functools import lru_cache
from hashlib import file_digest, sha256
import json
import math
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory

import numpy as np
from scipy.signal import resample_poly

# Import the scene exporter first to expose the original authoring modules.
from export_live_cutscenes import ASSETS
from soundtrack import RATE, soundtrack


MODEL_HASH = '0405777e332906f0644e08a680f7cfdc2137ea864090079c1fdd30a43c1b8761'
VOICE_RATE = 24_000
EDGE = .028
VOICE_NAMES = {
    'none': 'ru_alexandr',
    'denis': 'ru_dmitriy',
    'vlad': 'ru_marat',
    'girl': 'ru_karina',
    'seryoga': 'ru_roman',
    'passerby': 'ru_bogdan',
    'artem': 'ru_eduard',
    'grisha': 'ru_igor',
    'liza': 'ru_ekaterina',
    'mark': 'ru_gamat',
    'woman': 'ru_zinaida',
}
SPEAKER_OVERRIDES = {
    'Медсестра': 'ru_oksana',
    'Соседка': 'ru_zinaida',
    'Рыбак': 'ru_sibday',
}
CHORUS = tuple(VOICE_NAMES[role] for role in ('denis', 'grisha', 'liza'))
MAXIMUM_TEMPO = 1.36
STRESS = {
    'адмирала': 'адмир+ала', 'трибуца': 'тр+ибуца', 'черокова': 'черок+ова',
    'плаза': 'пл+аза', 'плазы': 'пл+азы', 'пепельница': 'п+епельница',
    'вкусвиллы': 'вкусв+иллы', 'фреш': 'фр+еш', 'озон': 'оз+он', 'хлебника': 'хл+ебника',
    'навайбкодит': 'навайбк+одит', 'навайбкодю': 'навайбк+одю',
    'джинна': 'дж+инна', 'нахуй': 'н+ахуй', 'ебало': 'еб+ало',
    'сиськи': 'с+иськи', 'свитипса': 'свит+ипса', 'зелье': 'з+елье',
    'серёга': 'серёга', 'серёгой': 'серёгой', 'серёге': 'серёге', 'вор': 'в+ор',
}
NUMBERS = {
    '5': 'пять', '6': 'шесть', '6-й': 'шестой', '7': 'семь',
    '15': 'пятнадцать', '22': 'двадцать два', '35': 'тридцать пять',
}


def read_scenes(path):
    scenes = json.loads(path.read_text(encoding='utf-8'))['clips']
    if not scenes or len({scene['id'] for scene in scenes}) != len(scenes):
        raise ValueError('Expected unique nonempty story scene list')
    for scene in scenes:
        duration = scene['duration']
        if not re.fullmatch('[a-z][a-z_0-9]*', scene['id']) or not 0. < duration < math.inf:
            raise ValueError(f'Invalid scene: {scene}')
        previous_end = 0.
        for cue in scene['cues']:
            # LiveCutscene displays the first active cue in timestamp order.
            cue['start'] = max(cue['start'], previous_end)
            if not 0. <= cue['start'] < cue['end'] <= duration:
                raise ValueError(f'No visible subtitle window in {scene["id"]}: {cue}')
            previous_end = cue['end']
    return scenes


def speech_for(cue):
    caption = cue['caption'].strip()
    role = cue['speaker']
    if re.fullmatch(r'\[.+\]', caption):
        return None
    label, sep, text = caption.partition(': ')
    if not sep or (role == 'none' and label not in ('Хор', 'Все')):
        label, text = '', caption
    if role == 'woman' and re.fullmatch(r'а(?:-а)+!', text, flags=re.IGNORECASE):
        return None
    if not text:
        raise ValueError(f'Empty spoken cue: {caption}')
    voices = CHORUS if label in ('Хор', 'Все') else (SPEAKER_OVERRIDES.get(label, VOICE_NAMES[role]),)
    if role == 'none' and caption.startswith('Адмирала Черокова, 22 ·'):
        # The phone conversation speaks the entrance and floor. Leave room for the shout.
        text = 'Черокова, 22'
    if text == 'Все собрались. Начинаем!':
        text = 'Все собрались, начинаем!'
    text = text.replace('Ozon Fresh', 'Озон Фреш').replace('God of War', 'Год оф Вор').replace('КБ', 'ка бэ')
    text = text.replace(' · ', '. ').replace('…', ', ').translate(str.maketrans('', '', '«»"'))
    text = re.sub(r'\d+(?:-й)?', lambda match: NUMBERS[match.group()], text)
    return voices, text.strip()


class Voices:
    def __init__(self, model_file, accent_dir):
        import torch
        from ruaccent import RUAccent

        with model_file.open('rb') as source:
            if file_digest(source, 'sha256').hexdigest() != MODEL_HASH:
                raise ValueError('Expected the verified Silero v5_cis_base_nostress weights')
        # A checked torch.package uses the upstream inference implementation.
        torch.set_num_threads(2)
        self.torch = torch
        self.model = torch.package.PackageImporter(model_file).load_pickle('tts_models', 'model')
        self.model.to(torch.device('cpu'))
        self.accent = RUAccent()
        self.accent.load(omograph_model_size='tiny2', use_dictionary=True,
                         custom_dict=STRESS, workdir=str(accent_dir))

    @lru_cache(maxsize=192)
    def phrase(self, text, voice):
        accent = self.accent.process_all(text)
        digest = sha256(f'{voice}:{accent}'.encode()).digest()
        self.torch.manual_seed(int.from_bytes(digest[:4], 'big'))
        with self.torch.inference_mode():
            line = self.model.apply_tts(text=accent, speaker=voice, sample_rate=VOICE_RATE)
        samples = line.detach().cpu().numpy().astype(np.float32, copy=False)
        return trim(samples), accent


def trim(samples):
    if samples.ndim != 1 or not len(samples) or not np.isfinite(samples).all():
        raise ValueError('Invalid synthesized signal')
    window = VOICE_RATE // 100
    tail = (-len(samples)) % window
    windows = np.pad(samples, (0, tail)).reshape((-1, window))
    rms = np.sqrt(np.mean(windows ** 2, axis=1))
    active = np.flatnonzero(rms > max(.0005, rms.max() * .022))
    if not active.size:
        raise ValueError('Synthesized cue contains no audible speech')
    start = max(0, (active[0] - 2) * window)
    end = min(len(samples), (active[-1] + 3) * window)
    return samples[start:end]


def speech_samples(work, cue):
    spoken = speech_for(cue)
    if spoken is None:
        return (), ''
    cast, text = spoken
    lines = [work.phrase(text, voice) for voice in cast]
    return tuple(signal for signal, _ in lines), lines[0][1]


def atempo(signal, speed):
    result = subprocess.run(['ffmpeg', '-nostdin', '-hide_banner', '-loglevel', 'error',
                             '-f', 'f32le', '-ar', str(VOICE_RATE), '-ac', '1', '-i', 'pipe:0',
                             '-af', f'atempo={speed:.6f}', '-f', 'f32le', 'pipe:1'],
                            input=signal.astype('<f4', copy=False).tobytes(), capture_output=True, check=True)
    return np.frombuffer(result.stdout, dtype='<f4')


def fit(signal, samples, maximum_tempo):
    factor = len(signal) / samples
    if factor <= 1.:
        return signal, 1.
    # Adjust against the output length as WSOLA rounds to a sample block.
    speed = min(maximum_tempo, factor * 1.015)
    adjusted = atempo(signal, speed)
    if len(adjusted) > samples and speed < maximum_tempo:
        speed = min(maximum_tempo, speed * (len(adjusted) / samples) * 1.015)
        adjusted = atempo(signal, speed)
    if not len(adjusted) or len(adjusted) > samples:
        raise ValueError(f'{factor:.2f}× ({len(signal) / VOICE_RATE:.2f}s in {samples / VOICE_RATE:.2f}s)')
    return adjusted, speed


def level(signal):
    # Match perceived levels across roles while leaving headroom on accented syllables.
    loudness = np.sqrt(np.mean(signal ** 2))
    gain = min(.88 / max(float(np.abs(signal).max()), .0001), .115 / max(float(loudness), .0001))
    result = signal * gain
    fade = min(VOICE_RATE // 120, len(result) // 2)
    if fade:
        ramp = np.linspace(0., 1., fade, dtype=np.float32)
        result[:fade] *= ramp
        result[-fade:] *= ramp[::-1]
    return result


def prepare(scenes, work, maximum_tempo, measure_only):
    performances = {}
    timings = []
    problems = []
    for scene in scenes:
        cues = []
        for cue in scene['cues']:
            signals, accent = speech_samples(work, cue)
            if not signals:
                continue
            available = round((cue['end'] - cue['start'] - 2 * EDGE) * VOICE_RATE)
            if available <= 0:
                raise ValueError(f'No room around the cue in {scene["id"]}: {cue["caption"]}')
            longest = max(map(len, signals))
            fit_ratio = longest / available
            timings.append({'scene': scene['id'], **cue, 'spoken': accent,
                            'voice_seconds': longest / VOICE_RATE, 'tempo_needed': fit_ratio})
            if measure_only:
                continue
            try:
                if fit_ratio > maximum_tempo:
                    raise ValueError(f'{fit_ratio:.2f}×')
                take = tuple(level(fit(signal, available, maximum_tempo)[0]) for signal in signals)
            except ValueError as error:
                problems.append(f'{scene["id"]} {cue["start"]:.2f}–{cue["end"]:.2f} {error} {cue["caption"]}')
                continue
            cues.append((cue, take))
        performances[scene['id']] = cues
        print(f'{scene["id"]}: {sum(speech_for(cue) is not None for cue in scene["cues"])} spoken cues', flush=True)
    return performances, timings, problems


def mix_scene(name, duration, cues):
    bed = soundtrack(name, duration)
    foreground = np.zeros_like(bed)
    envelope = np.ones(len(bed), np.float32)
    for cue, voices in cues:
        start = round((cue['start'] + EDGE) * RATE)
        end = start
        for index, voice in enumerate(voices):
            signal = resample_poly(voice, RATE, VOICE_RATE)
            finish = start + len(signal)
            if finish > round(cue['end'] * RATE):
                raise ValueError(f'{name}: speech extends outside a subtitle window')
            pan = 0. if len(voices) == 1 else (-.30, .10, .30)[index]
            amplitude = .92 if len(voices) == 1 else .40
            left = amplitude * math.sqrt(1. - pan)
            right = amplitude * math.sqrt(1. + pan)
            foreground[start:finish, 0] += signal * left
            foreground[start:finish, 1] += signal * right
            end = max(end, finish)
        attack = max(0, start - round(.08 * RATE))
        release = min(len(bed), end + round(.14 * RATE))
        duck = .33
        envelope[attack:start] = np.minimum(envelope[attack:start], np.linspace(1., duck, start - attack))
        envelope[start:end] = np.minimum(envelope[start:end], duck)
        envelope[end:release] = np.minimum(envelope[end:release], np.linspace(duck, 1., release - end))
    mixed = foreground + bed * envelope[:, None]
    peak = float(np.abs(mixed).max())
    if not np.isfinite(mixed).all() or peak <= .001:
        raise ValueError(f'{name}: silent or invalid mix')
    return mixed * min(1., .94 / peak)


def encode(output, waveform, duration):
    subprocess.run(['ffmpeg', '-nostdin', '-hide_banner', '-loglevel', 'error', '-y',
                    '-f', 'f32le', '-ar', str(RATE), '-ac', '2', '-i', 'pipe:0',
                    '-vn', '-c:a', 'aac', '-b:a', '60k', '-movflags', '+faststart', str(output)],
                   input=waveform.astype('<f4', copy=False).tobytes(), check=True)
    data = json.loads(subprocess.check_output(['ffprobe', '-v', 'error', '-show_streams',
                                                '-of', 'json', str(output)]))['streams']
    if len(data) != 1 or data[0]['codec_name'] != 'aac' or data[0]['codec_type'] != 'audio':
        raise ValueError(f'{output.name}: expected one AAC audio stream')
    if abs(float(data[0]['duration']) - duration) > .035:
        raise ValueError(f'{output.name}: audio duration disagrees with the timeline')
    if int(data[0]['bit_rate']) > 64_000:
        raise ValueError(f'{output.name}: AAC exceeds the story audio bitrate limit')


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('--story', type=Path, required=True, help='plaza-story.json from pc/export_story.py')
    parser.add_argument('--model', type=Path, required=True, help='Verified local v5_cis_base_nostress.pt')
    parser.add_argument('--accent-dir', type=Path, required=True, help='Local RUAccent model directory')
    parser.add_argument('--out', type=Path, default=ASSETS / 'story-audio')
    parser.add_argument('--report', type=Path, help='Write natural cue lengths and requested tempos as JSON')
    parser.add_argument('--measure', action='store_true', help='Measure voices without changing audio assets')
    args = parser.parse_args()
    scenes = read_scenes(args.story)
    args.accent_dir.mkdir(parents=True, exist_ok=True)
    voices = Voices(args.model, args.accent_dir)
    takes, timing, problems = prepare(scenes, voices, maximum_tempo=MAXIMUM_TEMPO, measure_only=args.measure)
    if args.report:
        args.report.write_text(json.dumps(timing, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    if args.measure:
        return
    if problems:
        raise ValueError('Stretch the matching subtitles before mixing:\n' + '\n'.join(problems))
    args.out = args.out.resolve()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    cache_parent = ASSETS.parent if args.out.parent == ASSETS else args.out.parent
    with TemporaryDirectory(prefix='cutscene-audio-', dir=cache_parent) as cache:
        for scene in scenes:
            name, duration = scene['id'], scene['duration']
            mixed = mix_scene(name, duration, takes[name])
            encode(Path(cache) / (name + '.m4a'), mixed, duration)
        args.out.mkdir(exist_ok=True)
        for track in Path(cache).iterdir():
            track.replace(args.out / track.name)
    print(f'{len(scenes)} audio tracks, {len(timing)} voiced cues')


if __name__ == '__main__':
    main()
