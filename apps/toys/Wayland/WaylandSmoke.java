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
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.effect.DropShadow;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;

/** Exercise real stages, controls, text, effects and repeated native-surface changes. */
public final class WaylandSmoke extends Application {
    @Override public void start(Stage stage) {
        var options = getParameters().getRaw();
        boolean kiosk = options.contains("--kiosk");
        boolean stress = options.contains("--stress");
        boolean checkSize = options.contains("--check-size");
        String capture = System.getProperty("smoke.capture");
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
        second.setScene(new Scene(new Group(marker), 280, 150, Color.BLACK));
        if (stress) second.show();

        new AnimationTimer() {
            int pulse;
            double resizedWidth, resizedHeight;
            Path waitingFor;

            @Override public void handle(long now) {
                try {
                    if (waitingFor != null && !Files.exists(waitingFor)) return;
                    waitingFor = null;
                    pulse++;
                    if (pulse == 15 || pulse == 45 || pulse == 80) {
                        int pixel = scene.snapshot(null).getPixelReader().getArgb(40, 40);
                        if (pixel != (pulse == 15 ? 0xffff0000 : 0xff00ff00)) {
                            throw new AssertionError("Unexpected scene pixel at pulse " + pulse);
                        }
                        if (pulse == 45) {
                            resizedWidth = scene.getWidth();
                            resizedHeight = scene.getHeight();
                            if (checkSize && (resizedWidth == 360 || resizedHeight == 220)) {
                                throw new AssertionError("Resize was ignored");
                            }
                        }
                        if (checkSize && pulse == 80 && (scene.getWidth() != resizedWidth ||
                                scene.getHeight() != resizedHeight)) {
                            throw new AssertionError("Reopening changed the scene size");
                        }
                        System.out.printf("Pulse %d %.0fx%.0f %08x scale %.1f%n", pulse,
                                scene.getWidth(), scene.getHeight(), pixel, stage.getOutputScaleX());
                        if (capture != null) waitingFor = Path.of(capture, "resume-" + pulse);
                    }
                    if (pulse == 20) {
                        box.setFill(Color.LIME);
                        if (!kiosk) {
                            stage.setWidth(512);
                            stage.setHeight(320);
                        }
                    }
                    if (pulse == 55) {
                        stage.hide();
                        stage.show();
                    }
                    if (stress) {
                        dot.setTranslateX(65 * Math.sin(pulse * 0.1));
                        marker.setTranslateX(pulse % 180);
                        if (pulse > 80 && pulse % 20 == 0) {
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
                    if (pulse == (stress ? 320 : 90)) {
                        stop();
                        System.out.println("PASSED");
                        Platform.exit();
                    }
                } catch (Throwable failure) {
                    failure.printStackTrace();
                    System.exit(1);
                }
            }
        }.start();
    }

    public static void main(String[] args) { launch(args); }
}
