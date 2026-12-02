"""Create original offline cutscene sound and remux it with H.264 video."""
from argparse import ArgumentParser
from pathlib import Path
from tempfile import TemporaryDirectory
import json
import math
import subprocess
import zlib

import numpy as np


RATE = 48_000
TAU = 2*np.pi
TEMPO = 123.2
# The first 24 Hz frame with the vial at Seryoga's lips in staged.epilogue.
EPILOGUE_SIP_AT = 8.125


def clock(seconds):
    return np.arange(max(1, math.ceil(seconds*RATE)))/RATE


def noise(rng, n, low, high):
    hz = np.fft.rfftfreq(n, 1/RATE)
    gain = (1.-np.exp(-(hz/low)**2))*np.exp(-(hz/high)**2)
    raw = np.fft.irfft(np.fft.rfft(rng.standard_normal(n))*gain, n)
    return raw/max(.000001, np.sqrt(np.mean(raw**2)))


def edge(t, attack, release):
    return np.minimum(1., t/attack)*np.minimum(1., (t[-1]-t)/release)


class Mix:
    def __init__(self, shot, seconds):
        self.t = clock(seconds)
        self.audio = np.zeros((len(self.t), 2))
        self.rng = np.random.default_rng(zlib.crc32(shot.encode('utf-8'))+721)

    def add(self, at, track, gain=1., pan=0.):
        start = round(at*RATE)
        if start >= len(self.t):
            return
        trim = max(0,-start)
        offset = max(0,start)
        count = min(len(track)-trim, len(self.t)-offset)
        if count <= 0:
            return
        level = np.asarray(pan)
        if level.ndim:
            level = level[trim:trim+count,None]
        ears = np.sqrt(.5*(1.+level*np.array([-1.,1.])))
        clip = track[trim:trim+count]
        self.audio[offset:offset+count] += gain*clip[:,None]*ears

    def ambient(self, kind, start=0., end=None):
        end = self.t[-1]+1/RATE if end is None else end
        t = clock(max(.001,end-start))
        wind = noise(self.rng,len(t),45.,375.)
        bed = noise(self.rng,len(t),260.,2100.)
        if kind == 'city':
            motion = .71+.21*np.sin(t*1.3+.4)+.08*np.sin(t*2.27)
            main = .016*wind*motion+.0055*bed
            blur = .0038
        elif kind == 'canal':
            lap = .27+.54*np.sin(t*4.8+.33)**2+.19*np.sin(t*7.2)**2
            main = .010*wind+.010*bed*lap+.0022*noise(self.rng,len(t),1300.,5500.)
            blur = .0048
        else:
            hum = .0032*np.sin(TAU*72.*t)+.0015*np.sin(TAU*119.*t+.33)
            main = .008*wind+.0038*bed+hum
            blur = .0026
        fade = edge(t,.085,.21)
        self.add(start, main*fade)
        # Decorrelated low ambience gives a stable quiet stereo space.
        for side in (-1,1):
            diffuse = noise(self.rng,len(t),280.,1720.)*fade
            self.add(start, diffuse, blur, side*.78)

    def finish(self):
        self.audio *= edge(self.t,.033,.070)[:,None]
        peak = np.max(abs(self.audio))
        return (self.audio*min(1.,.82/max(.001,peak))).astype('<f4')


def modes(t, frequencies, decay):
    return sum(weight*np.sin(TAU*hz*t)*np.exp(-t/fall) for hz,weight,fall in zip(frequencies, decay[0], decay[1], strict=True))


def metal(mix, seconds=.38):
    t = clock(seconds)
    ring = modes(t,(709,1327,1821,2527,3299),((.43,.24,.22,.12,.11),(.14,.16,.093,.08,.051)))
    onset = .23*noise(mix.rng,len(t),930.,5600.)*np.exp(-t/.014)
    return (ring+onset)*edge(t,.003,.053)


def contact(mix, seconds=.30):
    t = clock(seconds)
    body = np.sin(TAU*(64.*t+4.6*(1.-np.exp(-22.*t))))*np.exp(-t/.052)
    rubble = noise(mix.rng,len(t),165.,1580.)*np.exp(-t/.036)
    return (.58*body+.31*rubble)*edge(t,.003,.035)


def swish(mix, seconds):
    t = clock(seconds)
    rise = np.sin(np.pi*np.minimum(t/seconds,1.))**.95
    cloth = noise(mix.rng,len(t),260.,2860.)
    air = noise(mix.rng,len(t),70.,410.)
    return (.64*cloth+.36*air)*rise*edge(t,.025,.045)


def pour(mix):
    t = clock(.96)
    froth = noise(mix.rng,len(t),620.,4860.)
    churn = noise(mix.rng,len(t),138.,820.)
    wave = np.minimum(t/.075,1.)*np.exp(-t/.34)
    bubble = .26*np.sin(TAU*(172*t+28*t*t))*np.exp(-t/.069)
    return (wave*(.56*froth+.38*churn)+bubble)*edge(t,.011,.070)


def epilogue_sip(mix):
    """Two close wet pulls and a small swallow as the vial empties."""
    rng = np.random.default_rng(72383)
    t = clock(.552)

    def suction(start, end, flutter):
        pressure = np.clip((t-start)/.018,0.,1.)*np.clip((end-t)/.062,0.,1.)
        return pressure*(.69+.31*np.sin(TAU*flutter*(t-start))**2)

    pulls = suction(.008,.178,12.)+.88*suction(.184,.402,17.)
    lip = noise(rng,len(t),610.,3850.)*pulls
    liquid = noise(rng,len(t),185.,1350.)*pulls
    wet = .48*lip+.51*liquid
    for start, frequency, level in ((.038,481.,.31),(.074,365.,.19),(.124,549.,.22),
                                     (.198,640.,.29),(.252,398.,.22),(.293,520.,.28),(.347,720.,.19)):
        local = np.maximum(0.,t-start)
        wet += level*(1.-np.exp(-local/.0015))*np.exp(-local/.016)*np.sin(
            TAU*(frequency*local+2100.*local*local))

    tail = np.maximum(0.,t-.416)
    swallow = (1.-np.exp(-tail/.006))*np.exp(-tail/.034)
    throat = .51*np.sin(TAU*(113.*tail+1.7*(1.-np.exp(-23.*tail))))
    throat += .36*noise(rng,len(t),166.,1080.)
    mix.add(EPILOGUE_SIP_AT,(wet+swallow*throat)*edge(t,.005,.046),.205,.11)


def steps(mix, start, end, count, gain, *, pause_at=float('inf'), pause_for=0.):
    for i, at in enumerate(np.linspace(start,end,count)):
        if at >= pause_at:
            at += pause_for
        mix.add(at,contact(mix,.16),gain*(1.-.13*(i%2)),(-.20,.22)[i%2])


def note(midi, seconds, plucked):
    t = clock(seconds)
    pitch = 440.*2**((midi-69.)/12.)
    tone = TAU*pitch*t+.020*np.sin(TAU*4.1*t)
    if plucked:
        sound = np.sin(tone)+.32*np.sin(2*tone+.18)*np.exp(-t/.09)+.10*np.sin(3*tone+.41)
        return sound*np.exp(-t/.21)*edge(t,.009,.072)
    sound = np.sin(tone)+.196*np.sin(tone*2+.12)+.08*np.sin(tone*3+.63)
    return sound*edge(t,.12,.18)


def score(mix, start, level, *, exposed=True):
    # A short original bell motif and soft bass, set to the dancers' cadence.
    beat = 60./TEMPO
    chords = ((51,58,63,67),(55,62,67,70),(48,55,60,62),(46,53,58,67))
    motif = ((0,75,.37),(.82,79,.25),(1.55,77,.33),(2.43,74,.28),
             (3.17,70,.38),(4.,72,.39),(4.91,74,.26),(5.61,67,.39),
             (6.45,70,.25),(7.25,75,.44))
    count = 1+int(max(0.,mix.t[-1]-start)/beat)
    for i in range(count):
        at = start+i*beat
        chord = chords[(i//4)%len(chords)]
        if i%4 == 0:
            for k,midi in enumerate(chord):
                mix.add(at+.018*k,note(midi,beat*3.88,False),.024*level,(-.35,-.14,.19,.34)[k])
        if i%2 == 0:
            mix.add(at,note(chord[0]-12,.39,True),.14*level)
        t = clock(.087)
        brush = noise(mix.rng,len(t),770.,4300.)*np.exp(-t/.022)*edge(t,.004,.012)
        mix.add(at+.006,brush,.040*level,(-.11,.16)[i%2])
    for measure in range(1+count//8):
        for position,midi,length in motif:
            mix.add(start+(8.*measure+position)*beat,note(midi,length,True),
                    (.108 if exposed else .071)*level,.20-.39*(position%2<1))


def balcony_cry(mix, seconds, pitch=1.):
    """Original voiced open vowel, with breath and changing throat resonance."""
    t = clock(seconds)
    length = np.maximum(.001,t[-1])
    u = t/length
    strain = np.minimum(t / .23, 1.) * (1.-.60*u)**.65
    flutter = .66*np.sin(TAU*7.7*t+.42)+.21*np.sin(TAU*16.3*t)+.12*np.sin(TAU*37.6*t+.81)
    fundamental = pitch*(435.+123.*strain+23.*flutter+33.*np.exp(-8.*t))
    phase = np.cumsum(fundamental)*(TAU/RATE)
    a1 = 930. + 125.*np.sin(np.pi*u)
    a2 = 1410. + 280.*(1.-u)
    vocal = np.zeros_like(t)
    for harmonic in range(1,23):
        hz = fundamental*harmonic
        formants = (.75*np.exp(-.5*((hz-a1)/195.)**2)
                    +.63*np.exp(-.5*((hz-a2)/270.)**2)
                    +.35*np.exp(-.5*((hz-2650.)/410.)**2)
                    +.18*np.exp(-.5*((hz-3600.)/630.)**2))
        vocal += (formants+.035)/(harmonic**.64)*np.sin(harmonic*phase+.73*np.sin(harmonic*1.45))
    breath = noise(mix.rng,len(t),550.,4800.)
    vocal = (.78*vocal+.13*breath*(.66+.34*np.sin(phase)**2)+.038*np.sin(.5*phase))
    pressure = (.78+.22*flutter)*(.38+.46*np.sin(np.pi*u)**.52+.16*np.exp(-4.*t))
    attack, release = min(.105,seconds*.18), min(.24,seconds*.25)
    return vocal*pressure*edge(t,attack,release)


# Individual event times are in seconds in their own clip. They match the
# contact and motion times in render/hero_shots.py and staging/staged.py.
ROOMS = {'ending_director','ending_fired','epilogue'}
DANCE = {'sample','vlad_dance','vlad_again','credits'}
CANAL = {'canal_lift','canal_bucket','canal_snake'}


def soundtrack(shot, seconds):
    m = Mix(shot, seconds)
    # These voices play over the sound of the active district.
    if shot in ('grisha_call', 'grisha_hall'):
        return m.finish()
    if shot == 'denis_party':
        m.ambient('city',end=min(seconds,1.74))
        if seconds > 1.69:
            m.ambient('room',start=1.69)
    else:
        m.ambient('room' if shot in ROOMS else 'canal' if shot in CANAL else 'city')
    if shot in DANCE:
        score(m,.03,.94 if shot=='credits' else .67,exposed=shot=='credits')
    elif shot in ('denis_party','ending_director','ending_fired','epilogue'):
        at,level = {'denis_party':(1.69,1.04),'ending_director':(.02,.94),
                    'ending_fired':(3.08,.55),'epilogue':(11.65,.58)}[shot]
        score(m,at,level)
    if shot == 'epilogue':
        m.add(2.59,pour(m),.113,.14)
        m.add(3.58,pour(m),.093,.14)
        m.add(4.60,pour(m)[:round(.68*RATE)],.097,.14)
        m.add(7.40,metal(m,.22),.048,-.13)
        epilogue_sip(m)
        m.add(9.42,contact(m,.18),.093,-.08)
    if shot == 'arrival':
        steps(m,.77,4.72,8,.097)
    if shot == 'pocket_route':
        stop, count = (6.61, 7) if seconds > 8 else (5.79, 6)
        steps(m,.22,stop,count,.068)
    if shot == 'seryoga_ashtray':
        steps(m,.18,1.81,4,.047)
        m.add(2.50,metal(m),.25,.13)
        m.add(2.53,swish(m,.13),.063,.15)
        steps(m,3.22,5.20,5,.071)
        if seconds > 30:
            m.add(15.23,metal(m,.21),.058,.17)
            m.add(28.16,swish(m,.43),.073,-.15)
            m.add(29.88,swish(m,.71),.092,-.11)
        else:
            m.add(11.80,metal(m,.22),.045,.17)
            m.add(12.34,swish(m,.43),.073,-.15)
            m.add(13.45,swish(m,.71),.092,-.11)
            m.add(14.24,swish(m,.31),.049,-.07)
    if shot == 'artem_wakes':
        steps(m,.22,1.81,5,.069)
        m.add(2.00,swish(m,.63),.053,.13)
        m.add(3.77,contact(m,.24),.071,.16)
        m.add(3.86,swish(m,.57),.127,.09)
        m.add(4.31,swish(m,.82),.166,-.11)
        m.add(4.93,contact(m,.28),.080,-.09)
        m.add(6.47,swish(m,1.08),.102,.02)
        m.add(7.34,contact(m,.33),.110,-.03)
    if shot == 'bakery_liza':
        m.add(4.04,swish(m,.18),.065,-.11)
        m.add(4.83,contact(m,.15),.045,.09)
    if shot == 'grisha_balcony':
        from balcony_shot import GRISHA_TAKEOFF, GRISHA_TOUCH, RELEASE, WOMAN_TOUCH
        cry = balcony_cry(m, WOMAN_TOUCH - RELEASE - .20)
        approach = np.linspace(0.,1.,len(cry))
        m.add(RELEASE+.10,cry*(.34+.66*approach**.78),.72, -.62+.70*approach)
        m.add(RELEASE-.08,swish(m,WOMAN_TOUCH-RELEASE),.093,-.19)
        m.add(WOMAN_TOUCH,contact(m,.24),.16,.12)
        m.add(WOMAN_TOUCH+.14,contact(m,.17),.068,.15)
        m.add(WOMAN_TOUCH+.03,balcony_cry(m,.33,pitch=.70),.20,-.18)
        steps(m,GRISHA_TAKEOFF-1.21,GRISHA_TAKEOFF-.25,4,.095)
        for i, at in enumerate(np.arange(GRISHA_TAKEOFF, GRISHA_TOUCH-.10, .39)):
            m.add(at,swish(m,.27),.083-.004*i,-.19+.036*i)
        m.add(GRISHA_TOUCH,contact(m,.28),.20,-.09)
        m.add(GRISHA_TOUCH+.18,swish(m,.63),.064,-.06)
    if shot == 'canal_snake':
        m.add(3.79,metal(m,.32),.23,-.27)
        m.add(4.14,metal(m,.21),.11,-.16)
        m.add(4.53,pour(m),.245,.19)
        m.add(4.92,pour(m)[:round(.43*RATE)],.072,-.08)
    if shot == 'canal_lift':
        steps(m,.30,1.65,4,.074)
        extension = max(0., seconds - 15.4)
        dialogue_extension = min(1.30, extension)
        m.add(4.92+dialogue_extension,contact(m,.34),.20,-.16)
        # The contact and early footsteps precede Grisha's cue. Only the last step resumes after it.
        steps(m,6.25+dialogue_extension,7.92+dialogue_extension,4,.044,
              pause_at=8.96,pause_for=extension-dialogue_extension)
    if shot == 'canal_bucket':
        steps(m,.20,.86,3,.075)
        m.add(1.34,metal(m,.40),.181,-.21)
        m.add(1.76,metal(m,.27),.081,-.12)
        steps(m,2.49,4.45,5,.073)
        m.add(4.63,pour(m),.205,-.15)
        m.add(4.91,metal(m,.20),.063,-.15)
        m.add(5.53,pour(m)[:round(.79*RATE)],.144,-.17)
        m.add(6.02,metal(m,.31),.075,-.05)
        m.add(6.83,pour(m)[:round(.44*RATE)],.058,.06)
        if seconds > 8.:
            steps(m,7.98,9.73,5,.057)
            m.add(9.96,metal(m,.22),.044,-.09)
    if shot == 'denis_door':
        steps(m,.25,4.26,9,.072)
        steps(m,.59,4.63,8,.040)
        m.add(4.86,note(86,.16,True),.084,.22)
        m.add(5.68,metal(m,.31),.177,.18)
        m.add(5.78,contact(m,.36),.203,.13)
        m.add(6.14,swish(m,.45),.078,.03)
        steps(m,6.67,7.58,3,.069)
        score(m,6.01,.23,exposed=False)
    if shot == 'denis_party':
        steps(m,.21,1.51,4,.044)
    if shot == 'ending_director':
        m.add(2.31,swish(m,.49),.073,.08)
    if shot == 'post_credits':
        m.add(.57,metal(m,.25),.049,.10)
    return m.finish()


def video_duration(path):
    run = subprocess.run(['ffprobe','-v','error','-select_streams','v:0','-show_entries',
                          'stream=codec_name,duration:format=duration','-of','json',str(path)],
                         check=True,capture_output=True,text=True)
    metadata = json.loads(run.stdout)
    streams = metadata.get('streams',[])
    if len(streams)!=1 or streams[0].get('codec_name')!='h264':
        raise ValueError(f'Expected an H.264 video in {path.name}')
    duration = streams[0].get('duration',metadata.get('format',{}).get('duration'))
    seconds = float(duration)
    if not math.isfinite(seconds) or seconds <= 0:
        raise ValueError(f'No positive video duration in {path.name}')
    return seconds


def mux(source, destination, *, overwrite=False):
    if destination.exists() and not overwrite:
        raise FileExistsError(destination)
    seconds = video_duration(source)
    track = soundtrack(source.stem,seconds)
    with TemporaryDirectory(prefix='.soundtrack-',dir=destination.parent) as staging:
        temporary = Path(staging)/destination.name
        cmd = ['ffmpeg','-nostdin','-hide_banner','-loglevel','error','-i',str(source),
               '-f','f32le','-ar',str(RATE),'-ac','2','-i','pipe:0','-map','0:v:0','-map','1:a:0',
               '-c:v','copy','-c:a','aac','-profile:a','aac_low','-b:a','128k',
               '-movflags','+faststart',str(temporary)]
        subprocess.run(cmd,input=track.tobytes(),check=True)
        temporary.replace(destination)
    peak = max(.000001,np.max(abs(track)))
    print(f'{destination.name}: {seconds:.3f} s, H.264 copied, AAC LC stereo, peak {20*np.log10(peak):.1f} dBFS',flush=True)


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('input',type=Path,help='Folder with named H.264 clips, or one MP4')
    parser.add_argument('output',type=Path,help='Folder for the new MP4 files')
    parser.add_argument('--overwrite',action='store_true',help='Replace existing files in the output folder')
    args = parser.parse_args()
    if args.input.is_dir():
        clips = sorted(p for p in args.input.glob('*.mp4') if p.is_file() and not p.name.endswith('.partial.mp4'))
    else:
        clips = [args.input] if args.input.is_file() and args.input.suffix.lower()=='.mp4' else []
    if not clips:
        parser.error('The input contains no MP4 clips')
    destinations = [args.output/clip.name for clip in clips]
    if any(src.resolve()==dst.resolve() for src,dst in zip(clips,destinations,strict=True)):
        parser.error('Choose an output folder separate from the source videos')
    args.output.mkdir(parents=True,exist_ok=True)
    for src,dst in zip(clips,destinations,strict=True):
        mux(src,dst,overwrite=args.overwrite)


if __name__=='__main__':
    main()
