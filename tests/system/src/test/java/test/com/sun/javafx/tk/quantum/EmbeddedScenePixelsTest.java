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

package test.com.sun.javafx.tk.quantum;

import com.sun.javafx.cursor.CursorFrame;
import com.sun.javafx.embed.EmbeddedSceneInterface;
import com.sun.javafx.embed.EmbeddedStageInterface;
import com.sun.javafx.embed.HostInterface;
import com.sun.javafx.stage.EmbeddedWindow;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class EmbeddedScenePixelsTest implements HostInterface {
    private static final int WIDTH = 64;
    private static final int HEIGHT = 32;
    private static final int RED = 0xffff0000;
    private static final int BLUE = 0xff0000ff;
    private final Semaphore frames = new Semaphore(0);
    private volatile EmbeddedSceneInterface peer;
    private EmbeddedWindow window;
    private Rectangle tile;

    @BeforeAll
    public static void start() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    public static void stop() {
        Platform.exit();
    }

    private static void runOnFXThread(Runnable action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action, null);
        Platform.runLater(task);
        task.get(10, TimeUnit.SECONDS);
    }

    @BeforeEach
    public void createScene() throws Exception {
        runOnFXThread(() -> {
            window = new EmbeddedWindow(this);
            tile = new Rectangle(WIDTH / 2, HEIGHT, Color.RED);
            window.setScene(new Scene(new Group(tile), WIDTH, HEIGHT, Color.TRANSPARENT));
            window.show();
        });
        awaitColor(RED);
    }

    @AfterEach
    public void hide() throws Exception {
        runOnFXThread(window::hide);
    }

    private void awaitColor(int color) throws Exception {
        IntBuffer pixels = IntBuffer.allocate(WIDTH * HEIGHT);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline
                && frames.tryAcquire(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
            if (peer.getPixels(pixels.clear(), WIDTH, HEIGHT) && pixels.get(0) == color) {
                return;
            }
        }
        fail("Timed out waiting for the embedded scene to repaint");
    }

    @Test
    public void copyIntersectionDuringResize() {
        // The host has already resized. The last painted frame has the same
        // area but a different stride. Only overlapping pixels may change.
        int width = WIDTH / 2;
        int height = HEIGHT * 2;
        IntBuffer dest = IntBuffer.allocate(width * height);
        dest.put(HEIGHT * width, BLUE);
        assertTrue(peer.getPixels(dest, width, height));
        assertEquals(RED, dest.get(width));
        assertEquals(RED, dest.get(HEIGHT * width - 1));
        assertEquals(BLUE, dest.get(HEIGHT * width));

        // A wider host also leaves a gap at the end of each copied row.
        width = WIDTH * 2;
        height = HEIGHT / 2;
        IntBuffer wider = ByteBuffer.allocateDirect(width * height * Integer.BYTES)
                .order(ByteOrder.nativeOrder()).asIntBuffer();
        wider.put(WIDTH, BLUE);
        assertTrue(peer.getPixels(wider, width, height));
        assertEquals(BLUE, wider.get(WIDTH));
        assertEquals(RED, wider.get(width));
        assertEquals(0, wider.get(width + WIDTH - 1));
    }

    @Test
    public void delayedReadAndIndependentHostBuffer() throws Exception {
        IntBuffer first = ByteBuffer.allocateDirect(WIDTH * HEIGHT * Integer.BYTES)
                .order(ByteOrder.nativeOrder()).asIntBuffer();
        assertTrue(peer.getPixels(first, WIDTH, HEIGHT));
        runOnFXThread(() -> tile.setFill(Color.BLUE));
        awaitColor(BLUE);

        // Read again outside the repaint callback, as an asynchronous host does.
        IntBuffer second = IntBuffer.allocate(WIDTH * HEIGHT);
        assertTrue(peer.getPixels(second, WIDTH, HEIGHT));
        for (int i = 0; i < WIDTH * HEIGHT; i++) {
            boolean inside = i % WIDTH < WIDTH / 2;
            assertEquals(inside ? RED : 0, first.get(i));
            assertEquals(inside ? BLUE : 0, second.get(i));
        }
    }

    @Test
    public void replaceSurfaceWhenScaleChanges() throws Exception {
        runOnFXThread(() -> {
            peer.setPixelScaleFactors(1.5f, 1.5f);
            tile.setFill(Color.BLUE);
        });
        int width = WIDTH * 3 / 2;
        int height = HEIGHT * 3 / 2;
        IntBuffer scaled = IntBuffer.allocate(width * height);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline
                && frames.tryAcquire(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
            if (peer.getPixels(scaled.clear(), WIDTH, HEIGHT)
                    && scaled.get((height - 1) * width) == BLUE) {
                assertEquals(BLUE, scaled.get(width / 2 - 1));
                assertEquals(0, scaled.get(width / 2));
                return;
            }
        }
        fail("Timed out waiting for the scaled frame");
    }

    @Override public void setEmbeddedStage(EmbeddedStageInterface stage) {
        if (stage != null) {
            stage.setSize(WIDTH, HEIGHT);
        }
    }

    @Override public void setEmbeddedScene(EmbeddedSceneInterface scene) {
        peer = scene;
        if (scene != null) {
            scene.setSize(WIDTH, HEIGHT);
            scene.setPixelScaleFactors(1.0f, 1.0f);
        }
    }

    @Override public void repaint() { frames.release(); }
    @Override public boolean requestFocus() { return false; }
    @Override public boolean traverseFocusOut(boolean forward) { return false; }
    @Override public boolean grabFocus() { return false; }
    @Override public void ungrabFocus() {}
    @Override public void setPreferredSize(int width, int height) {}
    @Override public void setEnabled(boolean enabled) {}
    @Override public void setCursor(CursorFrame frame) {}
}
