#!/usr/bin/env python3
"""Render the original hallway fight loop using NumPy, SciPy and FFmpeg."""

from argparse import ArgumentParser
import math
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

import numpy as np
from scipy.signal import butter, sosfilt


RATE = 44_100
BPM = 112
BEAT = 60 / BPM
ROOTS = (40, 43, 38, 33, 40, 36, 38, 35)
BASS = (
    (0, 0, .66, .28), (.75, 0, .20, .20), (1, 0, .40, .24), (1.5, 7, .37, .22),
    (2, 0, .64, .27), (2.75, 12, .20, .20), (3, 0, .38, .24), (3.5, 7, .38, .21),
)
GUITAR = (
    (0, .60, .20), (.75, .19, .12), (1.25, .17, .12), (1.75, .19, .13),
    (2, .45, .17), (2.75, .18, .12), (3.25, .17, .12), (3.5, .27, .14),
)
MELODY = (
    ((.5, 67, .60), (1.25, 71, .73), (2.5, 66, 1.13)),
    ((0, 62, .65), (1.5, 67, .42), (2.25, 69, .42), (3, 71, .72)),
    ((.5, 66, .82), (1.75, 69, .50), (2.75, 74, 1.01)),
    ((0, 73, .61), (1.5, 71, .42), (2.25, 69, 1.10)),
    ((0, 76, .62), (.75, 74, .28), (1.25, 71, .85), (2.5, 79, .72), (3.5, 78, .42)),
    ((.25, 76, .98), (1.75, 72, .68), (2.75, 67, 1.07)),
    ((.5, 69, .60), (1.25, 74, .42), (2.25, 78, .60), (3.25, 81, .62)),
    ((0, 78, .85), (1.5, 75, .78), (2.75, 71, .54), (3.5, 66, .32)),
)


def clock(seconds):
    return np.arange(round(seconds * RATE)) / RATE


def envelope(time, attack, release):
    rise = np.minimum(time / attack, 1)
    fall = np.minimum((time[-1] - time) / release, 1)
    return rise * fall


def band(signal, low, high):
    return sosfilt(butter(2, (low, high), btype="bandpass", fs=RATE, output="sos"), signal)


def pitch(note):
    return 440 * 2 ** ((note - 69) / 12)


def drum_phase(time, frequency, bend, decay):
    return math.tau * (frequency * time - bend * decay * np.expm1(-time / decay))


def kick():
    time = clock(.29)
    body = np.sin(drum_phase(time, 47, 110, .029)) * np.exp(-time / .072)
    attack = .20 * np.sin(math.tau * 1380 * time) * np.exp(-time / .006)
    return np.tanh(1.9 * (body + attack)) * envelope(time, .002, .025)


def snare(rng):
    time = clock(.31)
    wire = band(rng.standard_normal(len(time)), 960, 7700) * np.exp(-time / .072)
    drumhead = np.sin(drum_phase(time, 173, 41, .019)) * np.exp(-time / .035)
    rim = .33 * np.sin(math.tau * 530 * time) * np.exp(-time / .021)
    return np.tanh(1.4 * (.63 * wire + .60 * drumhead + rim)) * envelope(time, .001, .042)


def cymbal(rng, seconds, decay):
    time = clock(seconds)
    wash = band(rng.standard_normal(len(time)), 5300, 12400)
    for frequency in (5411, 6311, 7757, 9503):
        wash += .10 * np.sin(math.tau * frequency * time + rng.uniform(0, math.tau))
    return wash * np.exp(-time / decay) * envelope(time, .003, .025)


def tom(frequency):
    time = clock(.31)
    phase = drum_phase(time, frequency, 49, .034)
    body = (np.sin(phase) + .23 * np.sin(2.17 * phase)) * np.exp(-time / .088)
    return body * envelope(time, .003, .031)


def bass(note, length):
    time = clock(length + .045)
    phase = math.tau * pitch(note) * time
    sustain = np.sin(phase) + .28 * np.sin(2 * phase + .25)
    pick = (.42 * np.sin(3 * phase) + .23 * np.sin(5 * phase)) * np.exp(-time / .087)
    return np.tanh(1.06 * (sustain + pick)) * envelope(time, .005, .045) * np.exp(-time / .70)


def guitar(note, length, detune, pluck):
    time = clock(length + .040)
    muted = length < .13
    strings = np.zeros_like(time)
    for interval, gain in ((0, 1), (7, .76), (12, .46)):
        phase = math.tau * pitch(note + interval + detune) * time
        for harmonic in range(1, 14):
            ring = math.sin(math.pi * pluck * harmonic) / harmonic
            damping = .93 if muted else .27
            strings += gain * ring * np.sin(phase * harmonic * (1 + .000045 * harmonic ** 2)) * np.exp(
                -time * damping * (6 + harmonic))
    amplifier = np.tanh(4.8 * strings * envelope(time, .003, .04))
    cabinet = band(amplifier, 122, 4860)
    return .79 * cabinet + .19 * band(cabinet, 750, 2090)


def brass(note, length):
    time = clock(length + .072)
    frequency = pitch(note)
    scoop = .014 * frequency * .022 * np.expm1(-time / .022)
    vibrato = .13 * np.minimum(time / .28, 1) * np.sin(math.tau * 5.25 * time)
    phase = math.tau * (frequency * time + scoop) + vibrato
    bloom = -np.expm1(-time / .050)
    voice = np.sin(phase) + (.27 + .27 * bloom) * np.sin(2 * phase)
    voice += .24 * bloom * np.sin(3 * phase) + .13 * bloom * np.sin(5 * phase)
    voice += .29 * np.sin(phase + math.tau * 1.6 * time + .6)
    return np.tanh(.89 * voice) * envelope(time, .023, .072) * np.exp(-time / 1.4)


def render():
    rng = np.random.default_rng(326)
    mix = np.zeros((round(len(ROOTS) * 4 * BEAT * RATE), 2), dtype=np.float32)

    def put(beat, signal, gain, pan=0):
        start = round(beat * BEAT * RATE) % len(mix)
        lead = min(len(signal), len(mix) - start)
        stereo = signal[:, None] * (gain * np.sqrt((1 - pan, 1 + pan)))
        mix[start:start + lead] += stereo[:lead]
        mix[:len(signal) - lead] += stereo[lead:]

    foot = kick()
    for bar, root in enumerate(ROOTS):
        start = 4 * bar
        for beat, gain in ((0, .66), (1.5, .48), (2, .55), (3.5, .44)):
            put(start + beat, foot, gain)
        if bar % 4 == 2:
            put(start + 2.75, foot, .35)
        for beat in (1.012, 3.014):
            put(start + beat, snare(rng), .57)
        for division in range(8):
            offbeat = division % 2
            opened = division in (3, 7) and bar % 2 == 0
            ring, decay = (.23, .087) if opened else (.079, .027)
            put(start + division / 2 + .016 * offbeat, cymbal(rng, ring, decay),
                .22 if opened else .19 - .054 * offbeat, .23)
        if bar in (0, 4):
            put(start, cymbal(rng, .95, .31), .23, -.29)
        if bar in (3, 7):
            for beat, note, pan in ((3.25, 131, -.25), (3.50, 119, -.08), (3.75, 95, .19)):
                put(start + beat, tom(note), .34, pan)

        for beat, interval, length, gain in BASS:
            put(start + beat, bass(root + interval, length * BEAT), gain)
        guitar_root = root + 12 if root < 38 else root
        for beat, length, gain in GUITAR:
            put(start + beat, guitar(guitar_root, length * BEAT, -.036, .175), gain, -.73)
            put(start + beat + .009, guitar(guitar_root, length * BEAT, .039, .206), gain, .73)
        for beat, note, length in MELODY[bar]:
            put(start + beat, brass(note, length * BEAT), .19 if bar < 4 else .24, .10)
            if bar >= 4:
                put(start + beat + .016, brass(note - 12, length * BEAT), .093, -.38)

    # Circular early reflections preserve the tails across the loop seam.
    dry = mix.copy()
    for delay, gain in ((.028, .054), (.053, .040), (.096, .027)):
        mix += np.roll(dry[:, ::-1], round(delay * RATE), axis=0) * gain
    mix = np.tanh(mix)
    mix *= .80 / np.abs(mix).max()
    return mix


def main():
    target = Path(__file__).resolve().parents[1] / "app/src/main/assets/story-audio/grisha_hall_fight.ogg"
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=target)
    output = parser.parse_args().out
    mix = render()
    with TemporaryDirectory(dir=output.parent, prefix=".hall-fight-") as temporary:
        encoded = Path(temporary) / output.name
        subprocess.run(["ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error",
                        "-f", "f32le", "-ar", str(RATE), "-ac", "2", "-i", "pipe:0",
                        "-c:a", "libvorbis", "-q:a", "4.5", "-fflags", "+bitexact",
                        "-flags:a", "+bitexact", "-f", "ogg", encoded],
                       input=mix.astype("<f4", copy=False).tobytes(), check=True)
        encoded.replace(output)


if __name__ == "__main__":
    main()
