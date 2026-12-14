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

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;

/**
 * Run on an unlocked Windows desktop using an SDK built with -PINCLUDE_ES2=true.
 * Use -Dprism.order=es2 -Dprism.verbose=true and keep the window unobscured.
 * Verify that both scenes are presented and that no pixel format errors are logged.
 */
public class WinES2SceneChangeTest extends Application {
    @Override public void start(Stage stage) {
        Robot robot = new Robot();
        Scene first = new Scene(new Group(), 300, 200, Color.RED);
        Scene second = new Scene(new Group(), 300, 200, Color.LIME);
        stage.setScene(first);
        stage.show();
        new AnimationTimer() {
            private int changes;
            private long deadline;

            @Override public void handle(long now) {
                if (deadline == 0) {
                    deadline = now + 5_000_000_000L;
                }
                Scene scene = stage.getScene();
                var point = scene.getRoot().localToScreen(100, 100);
                if (point != null && scene.getFill().equals(robot.getPixelColor(point))) {
                    if (changes == 10) {
                        stop();
                        System.out.println("All scene replacements presented");
                        Platform.exit();
                    } else {
                        changes++;
                        stage.setScene(scene == first ? second : first);
                        deadline = 0;
                    }
                } else if (now > deadline) {
                    System.err.println("Scene was not presented after " + changes + " changes");
                    System.exit(1);
                }
            }
        }.start();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
