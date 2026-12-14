#!/usr/bin/env python3
"""Check actual composited output in an isolated, seatless Weston session."""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

from PIL import Image

HERE = Path(__file__).resolve().parent


def wait_until(check, process, log, timeout=30):
    deadline = time.monotonic() + timeout
    while not check():
        if process.poll() is not None or time.monotonic() > deadline:
            raise RuntimeError("Process exited early or timed out\n" + log.read_text()[-2200:])
        time.sleep(0.03)


def check_pipeline(env, pipeline, scale, folder):
    folder.mkdir()
    log = folder / "java.log"
    command = ["bash", str(HERE / "run.sh"), pipeline, "--kiosk"]
    with log.open("w") as output, subprocess.Popen(command, cwd=folder,
            env=dict(env, SMOKE_CAPTURE=str(folder)), stdout=output, stderr=subprocess.STDOUT) as app:
        try:
            for pulse in (15, 45, 80):
                wait_until(lambda: f"Pulse {pulse} " in log.read_text(), app, log)
                rgb = (255, 0, 0) if pulse == 15 else (0, 255, 0)
                # A scene snapshot can complete before the compositor presents.
                # Keep the stage stable until a matching output frame arrives.
                deadline = time.monotonic() + 4
                while True:
                    subprocess.run(["weston-screenshooter"], cwd=folder, env=env,
                                   check=True, timeout=5)
                    shot, = folder.glob("wayland-screenshot*.png")
                    with Image.open(shot) as image:
                        if image.size != (720 * scale, 480 * scale):
                            raise AssertionError(f"Wrong output size {image.size}")
                        pixels = image.convert("RGB")
                        count = dict((color, n) for n, color in pixels.getcolors(1 << 20)).get(rgb, 0)
                        valid = (pixels.getpixel((40 * scale, 40 * scale)) == rgb
                                 and pixels.getpixel((150 * scale, 60 * scale)) == (25, 25, 112)
                                 and count == 120 * 80 * scale * scale)
                    shot.unlink()
                    if valid:
                        break
                    if time.monotonic() > deadline:
                        raise AssertionError(f"{pipeline} {scale}x pulse {pulse} has {count} marker pixels")
                    time.sleep(0.05)
                (folder / f"resume-{pulse}").touch()
            app.wait(timeout=10)
            text = log.read_text()
            if app.returncode or "PASSED" not in text or "Exception" in text:
                raise AssertionError(text[-2200:])
            if pipeline == "zink" and "renderer: zink" not in text.lower():
                raise AssertionError("Missing Zink renderer")
            print(f"PASS {pipeline} {scale}x", flush=True)
        finally:
            if app.poll() is None:
                app.kill()


def run(scale, pipelines):
    with tempfile.TemporaryDirectory(prefix="jfx-weston-") as name:
        root = Path(name)
        env = dict(os.environ, XDG_RUNTIME_DIR=name, WAYLAND_DISPLAY="wayland-fx-test")
        env.pop("DISPLAY", None)
        log = root / "weston.log"
        # Debug capture is confined to this test's private runtime directory.
        command = ["weston", "--backend=headless", "--renderer=pixman", "--debug",
                   "--shell=kiosk-shell.so", "--no-config", "--idle-time=0",
                   "-S", env["WAYLAND_DISPLAY"], "--width=720", "--height=480",
                   f"--scale={scale}"]
        with log.open("w") as output, subprocess.Popen(command, cwd=root, env=env,
                stdout=output, stderr=subprocess.STDOUT) as server:
            try:
                wait_until((root / env["WAYLAND_DISPLAY"]).exists, server, log)
                for pipeline in pipelines:
                    check_pipeline(env, pipeline, scale, root / pipeline)
            finally:
                server.terminate()
                try:
                    server.wait(timeout=4)
                except subprocess.TimeoutExpired:
                    server.kill()


if __name__ == "__main__":
    for factor in (1, 2):
        run(factor, sys.argv[1:] or ["es2", "sw", "zink"])
