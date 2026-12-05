#!/usr/bin/env python3
"""Verify decoded video counts and record the cutscene file hashes."""
import argparse
from fractions import Fraction
import hashlib
import json
import math
from pathlib import Path
import subprocess

from film import load_shots


def probe(path):
    result = subprocess.run(['ffprobe', '-v', 'error', '-count_frames', '-show_entries',
                             'stream=codec_type,codec_name,profile,pix_fmt,width,height,r_frame_rate,nb_read_frames',
                             '-of', 'json', path], capture_output=True, text=True, check=True)
    if result.stderr:
        raise ValueError(f'FFprobe reports a decode error for {path.name}: {result.stderr.strip()}')
    return json.loads(result.stdout)['streams']


def digest(path):
    sha = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1024*1024), b''):
            sha.update(block)
    return sha.hexdigest()


def check(directory, modules, fps, audio):
    report = {}
    shots = load_shots(modules)
    for name,(duration,_) in shots.items():
        path = directory / f'{name}.mp4'
        streams = probe(path)
        video = next(stream for stream in streams if stream['codec_type'] == 'video')
        rows = video['width'], video['height']
        frames = int(video['nb_read_frames'])
        expected_frames = math.ceil(duration * fps)
        if video['codec_name'] != 'h264' or video['pix_fmt'] != 'yuv420p' or any(x % 2 or x < 2 for x in rows):
            raise ValueError(f'Incompatible Android video: {path.name}')
        if Fraction(video['r_frame_rate']) != fps or frames != expected_frames:
            raise ValueError(f'{path.name} has {frames} decoded frames at {video["r_frame_rate"]}; expected {expected_frames} at {fps}')
        sound = next((s['codec_name'] for s in streams if s['codec_type'] == 'audio'), None)
        if audio and sound != 'aac':
            raise ValueError(f'Expected an AAC track in {path.name}')
        report[name] = {'frames': frames, 'fps': fps, 'duration': round(frames/fps, 4),
                        'width': rows[0], 'height': rows[1], 'video': 'h264', 'audio': sound,
                        'bytes': path.stat().st_size, 'sha256': digest(path)}
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--module', required=True, type=Path, action='append')
    parser.add_argument('--fps', default=24, type=int)
    parser.add_argument('--audio', action='store_true')
    parser.add_argument('--manifest', type=Path)
    args = parser.parse_args()
    report = check(args.directory, args.module, args.fps, args.audio)
    for name,item in report.items():
        print(f'{name}.mp4 {item["width"]}×{item["height"]} {item["frames"]} frames, {item["duration"]:.3f}s')
    if args.manifest:
        args.manifest.write_text(json.dumps(report, indent=2, ensure_ascii=False) + '\n')
    print(f'{len(report)} verified cutscenes')


if __name__ == '__main__':
    main()
