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

package test.com.sun.prism;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import com.sun.glass.ui.Application;
import com.sun.glass.ui.Screen;
import com.sun.glass.ui.Window;
import com.sun.javafx.tk.RenderJob;
import com.sun.javafx.tk.Toolkit;
import com.sun.prism.GraphicsPipeline;
import com.sun.prism.GraphicsResource;
import com.sun.prism.PresentableState;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import test.util.Util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

// Exercise GLX with two real windows. A mutable PresentableState is reused
// across frames even when the native handle it describes has changed.
@EnabledOnOs(OS.LINUX)
public class ES2SwapChainTest {
    private static class State extends PresentableState {
        State(long handle) {
            nativeWindowHandle = handle;
            viewWidth = viewHeight = 100;
            update(1, 1, 1, 1, 1, 1);
        }

        void changeWindow(long handle) {
            nativeWindowHandle = handle;
        }
    }

    @Test
    public void testNativeWindowChange() throws Exception {
        assumeTrue(!"wayland".equals(System.getenv("GDK_BACKEND")));
        CountDownLatch started = new CountDownLatch(1);
        Util.startup(started, started::countDown);
        try {
            assumeTrue(GraphicsPipeline.getPipeline().getClass().getSimpleName().equals("ES2Pipeline"));
            var check = new FutureTask<Void>(() -> {
                var app = Application.GetApplication();
                Window first = app.createWindow(Screen.getMainScreen(), Window.UNTITLED);
                Window second = app.createWindow(Screen.getMainScreen(), Window.UNTITLED);
                try {
                    first.setVisible(true);
                    second.setVisible(true);
                    long initial = first.getNativeWindow();
                    long replacement = second.getNativeWindow();
                    assertNotEquals(0, initial);
                    assertNotEquals(0, replacement);
                    assertNotEquals(initial, replacement);
                    State state = new State(initial);
                    var render = new FutureTask<Void>(() -> {
                        var chain = GraphicsPipeline.getDefaultResourceFactory().createPresentable(state);
                        try {
                            assertFalse(chain.lockResources(state));
                            state.changeWindow(replacement);
                            assertTrue(chain.lockResources(state), "Old drawable must be retired");
                        } finally {
                            ((GraphicsResource) chain).dispose();
                        }
                        return null;
                    });
                    Toolkit.getToolkit().addRenderJob(new RenderJob(render));
                    render.get(5, TimeUnit.SECONDS);
                } finally {
                    second.close();
                    first.close();
                }
                return null;
            });
            Util.runAndWait(check);
            check.get();
        } finally {
            Util.shutdown();
        }
    }
}
