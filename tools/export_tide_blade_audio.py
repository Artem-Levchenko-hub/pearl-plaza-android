#!/usr/bin/env python3
"""Render the original Tide Blade swing and contact cues using a fixed noise seed."""
from array import array
from math import exp, pi, sin
from pathlib import Path
from random import Random
import subprocess
import sys
from tempfile import TemporaryDirectory
import wave

RATE = 32_000
RAW = Path(__file__).resolve().parents[1] / 'app/src/main/res/raw'


def metal(t):
    if t < 0:
        return 0.
    return exp(-t * 82) * (
        .61 * sin(2 * pi * 1199 * t) + .27 * sin(2 * pi * 1891 * t)
        + .12 * sin(2 * pi * 3217 * t)
    )


def sweep():
    noise = Random(4185)
    slow = fast = phase = 0.
    duration = .31
    for i in range(round(duration * RATE)):
        t = i / RATE
        u = t / duration
        sample = noise.uniform(-1, 1)
        fast += .29 * (sample - fast)
        slow += .032 * (sample - slow)
        phase += (212 - 130 * u) / RATE
        air = (fast - slow) * 1.47 + .27 * sin(2 * pi * phase)
        links = .14 * metal(t - .011) + .08 * metal(t - .039) + .060 * metal(t - .083)
        yield (sin(pi * u) ** 1.65 * air + links) * min(1., t / .006)


def contact():
    noise = Random(2891)
    soft = 0.
    for i in range(round(.155 * RATE)):
        t = i / RATE
        sample = noise.uniform(-1, 1)
        soft += .21 * (sample - soft)
        thud = .57 * exp(-t * 45) * sin(2 * pi * (115 * t - 190 * t * t))
        transient = .61 * soft * exp(-t * 113)
        clink = .19 * metal(t - .005) + .08 * metal(t - .031)
        yield (thud + transient + clink) * min(1., t / .004) * min(1., (.155 - t) / .015)


def encode(temporary, name, generate):
    signal = list(generate())
    scale = 26_000 / max(abs(sample) for sample in signal)
    samples = array('h', (round(sample * scale) for sample in signal))
    if sys.byteorder != 'little':
        samples.byteswap()
    source = temporary / f'{name}.wav'
    with wave.open(str(source), 'wb') as stream:
        stream.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
        stream.writeframes(samples.tobytes())
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(source), '-c:a', 'libvorbis',
                    '-q:a', '5', str(RAW / f'{name}.ogg')], check=True)


if __name__ == '__main__':
    with TemporaryDirectory() as temporary:
        for name, signal in (('tide_sweep', sweep), ('tide_contact', contact)):
            encode(Path(temporary), name, signal)
