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

package test.com.sun.javafx.application;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;

import org.junit.jupiter.api.Test;

import test.util.Util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RendererStartupFailureTest {
    @Test
    public void testFactoryFailure() throws IOException, InterruptedException {
        // STUBPipeline probes successfully and then throws on the render thread.
        // Bound the entire child lifetime, including event thread shutdown.
        var command = Util.createApplicationLaunchCommand(App.class.getName(), null,
                new String[] {"-Dglass.platform=headless", "-Dprism.order=stub"});
        Process child = new ProcessBuilder(command).inheritIO().start();
        try {
            assertTrue(child.waitFor(15, TimeUnit.SECONDS), "Renderer startup or shutdown timed out");
            assertEquals(0, child.exitValue());
        } finally {
            child.destroyForcibly();
        }
    }

    public static class App {
        public static void main(String[] args) {
            Throwable cause = assertThrows(RuntimeException.class, () -> Platform.startup(() -> {}));
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertInstanceOf(IllegalStateException.class, cause);
            assertEquals("Simulated live context failure", cause.getMessage());
        }
    }
}
