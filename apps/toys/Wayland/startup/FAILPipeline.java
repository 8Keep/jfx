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
package com.sun.prism.fail;

import com.sun.glass.ui.Screen;
import com.sun.prism.GraphicsPipeline;
import com.sun.prism.ResourceFactory;
import java.util.List;
import javafx.application.Platform;

/** A successful probe followed by a failed renderer setup on the Quantum thread. */
public final class FAILPipeline extends GraphicsPipeline {
    private static final RuntimeException EXPECTED = new IllegalStateException("Simulated live context failure");

    public static FAILPipeline getInstance() { return new FAILPipeline(); }
    @Override public boolean init() { return true; }
    @Override public int getAdapterOrdinal(Screen screen) { return 0; }
    @Override public ResourceFactory getResourceFactory(Screen screen) { throw EXPECTED; }
    @Override public ResourceFactory getDefaultResourceFactory(List<Screen> screens) { throw EXPECTED; }
    @Override public boolean is3DSupported() { return false; }
    @Override public boolean isVsyncSupported() { return false; }
    @Override public boolean supportsShaderType(ShaderType type) { return false; }
    @Override public boolean supportsShaderModel(ShaderModel model) { return false; }

    public static void main(String[] args) {
        try {
            Platform.startup(() -> { throw new AssertionError("Unexpected startup"); });
            throw new AssertionError("Resource factory failure was swallowed");
        } catch (RuntimeException failure) {
            Throwable cause = failure;
            while (cause.getCause() != null) cause = cause.getCause();
            if (cause != EXPECTED) throw failure;
        } finally {
            // A failed startup must release the launch and PlatformImpl waits.
            Platform.exit();
        }
        System.out.println("PASSED");
    }
}
