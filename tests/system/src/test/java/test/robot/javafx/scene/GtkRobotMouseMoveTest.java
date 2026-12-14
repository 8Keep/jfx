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

package test.robot.javafx.scene;

import java.util.concurrent.CountDownLatch;

import javafx.geometry.Point2D;
import javafx.scene.robot.Robot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import test.util.Util;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Run on Xvfb with "-extension XTEST" to exercise the unsupported case.
@EnabledOnOs(OS.LINUX)
public class GtkRobotMouseMoveTest {
    @Test
    public void testMouseMove() {
        CountDownLatch started = new CountDownLatch(1);
        Util.startup(started, started::countDown);
        try {
            Util.runAndWait(() -> {
                Robot robot = new Robot();
                Point2D before = robot.getMousePosition();
                Point2D target = before.equals(Point2D.ZERO) ? new Point2D(20, 20) : Point2D.ZERO;
                try {
                    robot.mouseMove(target);
                } catch (UnsupportedOperationException ex) {
                    // XWarpPointer works even without XTest. A rejected
                    // operation must leave the pointer where it was.
                    assertEquals(before, robot.getMousePosition());
                    return;
                }
                try {
                    assertEquals(target, robot.getMousePosition());
                } finally {
                    robot.mouseMove(before);
                }
            });
        } finally {
            Util.shutdown();
        }
    }
}
