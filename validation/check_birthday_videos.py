"""Check that every birthday event has an Android-decodable, seekable video in the APK."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_STORED, ZipFile


STEMS = """
arrival vlad_dance park_mark park_nastya seryoga_ashtray pocket_route
clinic_bench bakery_liza artem_wakes grisha_call grisha_wait grisha_hall vlad_again
grisha_balcony canal_lift canal_bucket canal_snake denis_door denis_party
ending_director ending_fired epilogue credits post_credits
""".split()


def check(apk):
    paths = {f"assets/birthday/{stem}.mp4" for stem in STEMS}
    total = 0
    with ZipFile(apk) as archive, TemporaryDirectory() as tmp:
        missing = paths - set(archive.namelist())
        if missing:
            raise ValueError(f"Missing birthday videos: {', '.join(sorted(missing))}")
        for path in sorted(paths):
            asset = archive.getinfo(path)
            if asset.compress_type != ZIP_STORED:
                raise ValueError(f"{path} cannot be opened as an Android asset file descriptor")
            video = Path(tmp) / Path(path).name
            with archive.open(asset) as source, video.open("wb") as target:
                shutil.copyfileobj(source, target)
            settings = json.loads(subprocess.check_output(
                ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_streams",
                 "-show_format", "-of", "json", str(video)], text=True))
            stream, = settings["streams"]
            duration = float(settings["format"]["duration"])
            if (stream["codec_name"], stream["pix_fmt"]) != ("h264", "yuv420p") or duration <= 1:
                raise ValueError(f"{path} is not a playable cinematic")
            if int(stream["nb_frames"]) <= 12:
                raise ValueError(f"{path} has no sustained frame sequence")
            subprocess.run(["ffmpeg", "-v", "error", "-xerror", "-threads", "1", "-i", str(video),
                            "-map", "0:v:0", "-f", "null", "-"], check=True)
            total += duration
            video.unlink()
    print(f"Birthday videos verified: {len(paths)} clips, {total:.1f} seconds")


if __name__ == "__main__":
    check(sys.argv[1])
