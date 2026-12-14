# GTK Wayland stage experiments

Build a shared Linux OpenJFX checkout with GTK 3.24 and its Wayland headers.
Keep the existing X11/GLX prerequisites. Use JDK 25 or later.

```sh
bash gradlew -PCOMPILE_WAYLAND=true :graphics:assemble :controls:assemble
bash apps/toys/Wayland/run.sh sw --stress --check-size
python3 apps/toys/Wayland/test-weston.py
```

For an existing application, set `GDK_BACKEND=wayland` explicitly. Keep
`-Dprism.order=sw` for a software-only test. X11 remains the default.
Use a floating desktop for the two-window resize check. Tiling compositors
may override requested sizes.

The automated test runs a private headless Weston with kiosk shell, Pixman
and weston-screenshooter. It needs Python 3 and Pillow. Five different
markers must appear on the composited output before scene snapshots run.
The test checks remapping, switching stages, 1×, 2×, HiDPI disabled at 2×
and the fallback path when the launcher passes a connected Wayland socket.

This is a stage rendering prototype. Placement, popups, input methods,
drag and drop, accessibility, transparent stages, mixed-DPI output changes
and embedding require more work. No desktop integration API is proposed.
