/*
 * Copyright (c) 2026, The OpenJFX contributors. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.effect.DropShadow;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;

/** Exercise real stages, controls, text, effects and repeated native-surface changes. */
public final class WaylandSmoke extends Application {
    private static volatile boolean completed;

    @Override public void start(Stage stage) {
        var options = getParameters().getRaw();
        boolean kiosk = options.contains("--kiosk");
        boolean stress = options.contains("--stress");
        boolean handoff = options.contains("--handoff");
        if (stress && handoff) throw new IllegalArgumentException("Run --stress and --handoff separately");
        boolean checkSize = options.contains("--check-size");
        String capture = System.getProperty("smoke.capture");
        Robot robot = options.contains("--screen-pixels") ? new Robot() : null;
        var box = new Rectangle(120, 80, Color.RED);
        var button = new Button("JavaFX presentation test");
        button.relocate(28, 110);
        button.setOnAction(e -> System.out.println("BUTTON"));
        var dot = new Circle(200, 48, 18, Color.GOLD);
        dot.setEffect(new DropShadow(8, Color.BLACK));
        var scene = new Scene(new Group(box, button, dot), 360, 220, Color.MIDNIGHTBLUE);
        stage.setTitle("Prism backend test");
        stage.setScene(scene);
        stage.show();

        var second = new Stage();
        var marker = new Rectangle(46, 46, Color.CYAN);
        second.setScene(new Scene(new Group(marker), 280, 150, Color.DARKGREEN));
        // Keep the first marker unobscured while Robot samples the real desktop.
        if (stress && robot == null) second.show();

        new AnimationTimer() {
            int pulse = 1;
            double initialWidth, initialHeight, resizedWidth, resizedHeight;
            Path waitingFor;
            long screenDeadline;

            private boolean checkFrame(Stage target, Color expected, long now) {
                // Check presentation first. A snapshot can force rendering and
                // otherwise hide a missing repaint or a stale swapchain.
                if (capture != null) {
                    if (waitingFor == null) {
                        waitingFor = Path.of(capture, "resume-" + pulse);
                        System.out.printf(Locale.ROOT, "Ready %d %.0fx%.0f scale %.1fx%.1f%n",
                                pulse, target.getScene().getWidth(), target.getScene().getHeight(),
                                target.getOutputScaleX(), target.getOutputScaleY());
                    }
                    if (!Files.exists(waitingFor)) return false;
                }
                if (robot != null) {
                    var point = target.getScene().getRoot().localToScreen(40, 40);
                    var actual = robot.getPixelColor(point);
                    if (!expected.equals(actual)) {
                        if (screenDeadline == 0) screenDeadline = now + 4_000_000_000L;
                        if (now < screenDeadline) return false;
                        throw new AssertionError("Pulse " + pulse + " screen pixel at " + point
                                + " was " + actual + ", expected " + expected);
                    }
                    screenDeadline = 0;
                }
                waitingFor = null;
                var current = target.getScene();
                var pixels = current.snapshot(null).getPixelReader();
                if (!expected.equals(pixels.getColor(40, 40))) {
                    throw new AssertionError("Unexpected scene pixel at pulse " + pulse);
                }
                System.out.printf(Locale.ROOT, "Pulse %d %.0fx%.0f %08x scale %.1f%n", pulse,
                        current.getWidth(), current.getHeight(), pixels.getArgb(40, 40),
                        target.getOutputScaleX());
                return true;
            }

            @Override public void handle(long now) {
                try {
                    if (pulse == 15) {
                        if (!checkFrame(stage, Color.RED, now)) return;
                        initialWidth = scene.getWidth();
                        initialHeight = scene.getHeight();
                    }
                    if (pulse == 20) {
                        box.setFill(Color.LIME);
                        if (!kiosk) {
                            stage.setWidth(512);
                            stage.setHeight(320);
                        }
                    }
                    if (pulse == 45) {
                        if (!checkFrame(stage, Color.LIME, now)) return;
                        resizedWidth = scene.getWidth();
                        resizedHeight = scene.getHeight();
                        if (checkSize && (resizedWidth == initialWidth || resizedHeight == initialHeight)) {
                            throw new AssertionError("Resize was ignored");
                        }
                    }
                    if (pulse == 55) {
                        stage.hide();
                        box.setFill(Color.MAGENTA);
                        stage.show();
                    }
                    if (pulse == 80) {
                        if (!checkFrame(stage, Color.MAGENTA, now)) return;
                        if (checkSize && (scene.getWidth() != resizedWidth ||
                                scene.getHeight() != resizedHeight)) {
                            throw new AssertionError("Reopening changed the scene size");
                        }
                        if (stress && robot != null) second.show();
                    }
                    if (handoff) {
                        if (pulse == 90) {
                            second.show();
                            stage.hide();
                        }
                        if (pulse == 110 && !checkFrame(second, Color.CYAN, now)) return;
                        if (pulse == 120) {
                            stage.show();
                            second.hide();
                            box.setFill(Color.YELLOW);
                        }
                        if (pulse == 140 && !checkFrame(stage, Color.YELLOW, now)) return;
                    }
                    if (stress) {
                        dot.setTranslateX(65 * Math.sin(pulse * 0.1));
                        marker.setTranslateX(pulse % 180);
                        // Recreate the swapchain while the native window remains
                        // mapped. WGL must reuse the original HWND pixel format.
                        if (pulse == 165) {
                            if (robot != null) second.hide();
                            var replacement = new Rectangle(80, 80, Color.BLUE);
                            stage.setScene(new Scene(new Group(replacement), scene.getWidth(),
                                    scene.getHeight(), Color.SILVER));
                        }
                        if (pulse == 185 && !checkFrame(stage, Color.BLUE, now)) return;
                        if (pulse == 195) stage.setScene(scene);
                        if (pulse == 215) {
                            if (!checkFrame(stage, Color.MAGENTA, now)) return;
                            if (robot != null) second.show();
                        }
                        if (pulse > 80 && pulse < 310 && pulse % 20 == 0 &&
                                (pulse < 165 || pulse > 215)) {
                            second.hide();
                            second.show();
                            stage.setWidth(440 + pulse % 170);
                        }
                        if (pulse == 310) {
                            int pixel = second.getScene().snapshot(null).getPixelReader()
                                    .getArgb(pulse % 180 + 10, 10);
                            if (pixel != 0xff00ffff) throw new AssertionError("Second scene failed");
                        }
                    }
                    if (pulse == (stress ? 320 : handoff ? 150 : 90)) {
                        stop();
                        completed = true;
                        Platform.exit();
                    }
                    pulse++;
                } catch (Throwable failure) {
                    failure.printStackTrace();
                    System.exit(1);
                }
            }
        }.start();
    }

    public static void main(String[] args) {
        // The render thread can stall while holding the lock needed for FX
        // shutdown. A watchdog on an independent thread also bounds that case.
        Thread.ofPlatform().daemon().start(() -> {
            try {
                Thread.sleep(120_000);
            } catch (InterruptedException interrupted) {
                return;
            }
            System.err.println("Timed out waiting for JavaFX to finish");
            Runtime.getRuntime().halt(1);
        });
        launch(args);
        if (!completed) throw new AssertionError("JavaFX exited before the test finished");
        System.out.println("PASSED");
    }
}
