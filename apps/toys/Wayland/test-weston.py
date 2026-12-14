#!/usr/bin/env python3
"""Check actual composited output in an isolated, seatless Weston session."""

import os
from pathlib import Path
import re
import socket
import subprocess
import sys
import tempfile
import time

from PIL import Image

HERE = Path(__file__).resolve().parent
PIPELINES = ("es2", "sw", "zink")
# An incorrectly sized unscaled buffer is invalid at 2x with odd dimensions.
WIDTH, HEIGHT = 721, 481
# Use a different marker each time. An old frame left on screen after a
# hide/show cycle or a change of active stage must never satisfy the next check.
FRAMES = {
    15: (255, 0, 0),
    45: (0, 255, 0),
    80: (255, 0, 255),
    110: (0, 255, 255),
    140: (255, 255, 0),
}


def wait_until(check, process, log, timeout=30):
    deadline = time.monotonic() + timeout
    while not check():
        if process.poll() is not None or time.monotonic() > deadline:
            raise RuntimeError("Process exited early or timed out\n" + log.read_text()[-2200:])
        time.sleep(0.03)


def check_frame(image, scale, pulse):
    if image.size != (WIDTH * scale, HEIGHT * scale):
        raise AssertionError(f"Wrong output size {image.size}")
    marker = FRAMES[pulse]
    if pulse == 110:  # The second stage has a smaller marker and a different background.
        w, h, background = 46, 46, (0, 100, 0)
    else:
        w, h, background = 120, 80, (25, 25, 112)
    rgb = image.convert("RGB")
    right, bottom = w * scale, h * scale
    # Check every marker pixel, the exact boundary on both axes and the
    # opposite edges of the surface to catch clipped or undersized buffers.
    if rgb.crop((0, 0, right, bottom)).getextrema() != tuple((c, c) for c in marker):
        return f"expected a {right}x{bottom} marker {marker}, sampled {rgb.getpixel((0, 0))}"
    for point in [(right, 0), (0, bottom), (rgb.width - 1, 0),
                  (0, rgb.height - 1), (rgb.width - 1, rgb.height - 1)]:
        actual = rgb.getpixel(point)
        if actual != background:
            return f"background at {point} was {actual}, expected {background}"
    return None


def check_log(text, pipeline):
    name = "sw.SWPipeline" if pipeline == "sw" else "es2.ES2Pipeline"
    if f"Initialized prism graphics pipeline: com.sun.prism.{name}" not in text:
        raise AssertionError(f"Missing {name} initialization")
    if pipeline != "sw" and "GLFactory using com.sun.prism.es2.WaylandGLFactory" not in text:
        raise AssertionError("Missing Wayland EGL factory")
    if pipeline == "zink" and not re.search(r"^\s*Renderer:\s*zink\b", text, re.I | re.M):
        raise AssertionError("Missing Zink renderer")
    if "PASSED" not in text.splitlines() or re.search(r"Exception|Error\b|uncaught:", text):
        raise AssertionError(text[-2200:])


def check_pipeline(env, pipeline, scale, folder, hidpi):
    folder.mkdir()
    log = folder / "java.log"
    command = ["bash", str(HERE / "run.sh"), pipeline, "--kiosk", "--handoff"]
    reported = scale if hidpi else 1
    if not hidpi:
        env = dict(env, JAVA_TOOL_OPTIONS=env.get("JAVA_TOOL_OPTIONS", "") + " -Dprism.allowhidpi=false")
    with log.open("w") as output, subprocess.Popen(command, cwd=folder,
            env=dict(env, SMOKE_CAPTURE=str(folder)), stdout=output, stderr=subprocess.STDOUT) as app:
        try:
            for pulse in FRAMES:
                wait_until(lambda: re.search(rf"^Ready {pulse} .*\n", log.read_text(), re.M),
                           app, log)
                ready = f"Ready {pulse} {WIDTH}x{HEIGHT} scale {reported}.0x{reported}.0"
                if ready not in log.read_text().splitlines():
                    raise AssertionError(f"Expected {ready}\n" + log.read_text()[-800:])
                # The compositor may still be presenting the last frame.
                # Hold the stage stable and defer JavaFX's own snapshot.
                deadline = time.monotonic() + 4
                while True:
                    subprocess.run(["weston-screenshooter"], cwd=folder, env=env,
                                   check=True, timeout=5)
                    shot, = folder.glob("wayland-screenshot*.png")
                    with Image.open(shot) as image:
                        mismatch = check_frame(image, scale, pulse)
                    shot.unlink()
                    if mismatch is None:
                        break
                    if time.monotonic() > deadline:
                        raise AssertionError(f"{pipeline} {scale}x pulse {pulse}: {mismatch}")
                    time.sleep(0.05)
                (folder / f"resume-{pulse}").touch()
            app.wait(timeout=10)
            text = log.read_text()
            if app.returncode:
                raise AssertionError(text[-2200:])
            check_log(text, pipeline)
            print(f"PASS {pipeline} {scale}x" + ("" if hidpi else " (HiDPI disabled)"), flush=True)
        finally:
            if app.poll() is None:
                app.kill()


def check_startup(env, root):
    # Run in fresh JVMs because the toolkit is initialized once per process.
    modules = HERE / "lib"
    native = str(modules)
    if not modules.exists():
        base = HERE.parents[2] / "modules"
        modules = os.pathsep.join(str(base / f"javafx.{m}/build/classes/java/main")
                                  for m in ("base", "graphics", "controls"))
        native = os.pathsep.join(sorted({str(f.parent) for f in
                                        (base / "javafx.graphics/build/libs").rglob("*.so")}))
    paths = ["--module-path", str(modules), "--add-modules", "javafx.controls"]
    java = ["java", *paths, "--enable-native-access=javafx.graphics",
            f"-Djava.library.path={native}", "-Dprism.verbose=true"]
    source = HERE / "startup"
    classes = root / "classes"
    subprocess.run(["javac", *paths, "--patch-module", f"javafx.graphics={source}",
                    "-d", str(classes), str(source / "FAILPipeline.java")],
                   check=True, env=env, timeout=30)
    result = subprocess.run([*java, "--patch-module", f"javafx.graphics={classes}",
                             "-Dprism.order=fail", "-m", "javafx.graphics/com.sun.prism.fail.FAILPipeline"],
                            env=env, timeout=15, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if result.returncode or "PASSED" not in result.stdout.splitlines() or "Exception in thread" in result.stdout:
        raise AssertionError(result.stdout[-2000:])
    print("PASS renderer startup failure and shutdown", flush=True)

    # A preconnected socket may be consumed exactly once. Do not leave a
    # working socket name for GTK to use if the EGL probe consumed its fd.
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as connection:
        connection.connect(str(root / env["WAYLAND_DISPLAY"]))
        inherited = dict(env, WAYLAND_SOCKET=str(connection.fileno()), WAYLAND_DISPLAY="no-such-display")
        result = subprocess.run([*java, "-Dprism.order=es2,sw", str(HERE / "WaylandSmoke.java"), "--kiosk"],
                                pass_fds=(connection.fileno(),), env=inherited, timeout=35,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        if result.returncode:
            raise AssertionError(result.stdout[-2000:])
        check_log(result.stdout, "sw")
    print("PASS inherited Wayland socket and software fallback", flush=True)


def run(scale, pipelines):
    with tempfile.TemporaryDirectory(prefix="jfx-weston-") as name:
        root = Path(name)
        env = dict(os.environ, XDG_RUNTIME_DIR=name, WAYLAND_DISPLAY="wayland-fx-test")
        env.pop("DISPLAY", None)
        env["GDK_BACKEND"] = "wayland"
        # libwayland gives a preconnected socket priority over WAYLAND_DISPLAY.
        env.pop("WAYLAND_SOCKET", None)
        log = root / "weston.log"
        # Debug capture is confined to this test's private runtime directory.
        command = ["weston", "--backend=headless", "--renderer=pixman", "--debug",
                   "--shell=kiosk-shell.so", "--no-config", "--idle-time=0",
                   "-S", env["WAYLAND_DISPLAY"], f"--width={WIDTH}", f"--height={HEIGHT}",
                   f"--scale={scale}"]
        with log.open("w") as output, subprocess.Popen(command, cwd=root, env=env,
                stdout=output, stderr=subprocess.STDOUT) as server:
            try:
                wait_until((root / env["WAYLAND_DISPLAY"]).exists, server, log)
                if scale == 1 and "startup" in pipelines:
                    check_startup(env, root)
                for pipeline in pipelines:
                    if pipeline == "startup":
                        continue
                    check_pipeline(env, pipeline, scale, root / pipeline, True)
                    if scale > 1:
                        check_pipeline(env, pipeline, scale, root / (pipeline + "-lores"), False)
            finally:
                server.terminate()
                try:
                    server.wait(timeout=4)
                except subprocess.TimeoutExpired:
                    server.kill()


if __name__ == "__main__":
    selected = tuple(dict.fromkeys(sys.argv[1:])) or (*PIPELINES, "startup")
    if any(name not in (*PIPELINES, "startup") for name in selected):
        sys.exit("Usage: test-weston.py [es2] [sw] [zink] [startup]")
    for factor in ((1,) if selected == ("startup",) else (1, 2)):
        run(factor, selected)
