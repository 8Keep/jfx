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

package com.sun.prism.es2;

import com.sun.glass.ui.gtk.GtkPlatformFactory;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/** Desktop OpenGL over EGL. Glass owns the display and native surfaces. */
final class WaylandGLFactory extends GLFactory {
    private static native long nProbe();
    private static native long nOpen(long display);
    private static native long nCreate(long context, long surface, int width, int height);
    private static native void nResize(long drawable, int width, int height);
    private static native void nBind(long context, long drawable);
    private static native boolean nPresent(long drawable);
    private static native void nRelease(long drawable);
    private static native long nHandle(long context);
    private static native void nClose(long context);

    private Context context;
    private final Set<Drawable> drawables = new HashSet<>();

    @Override boolean initialize(Class psClass, GLPixelFormat.Attributes attrs) {
        // Quantum probes the pipeline before Glass has opened its connection.
        nativeCtxInfo = nProbe();
        gl2 = nativeCtxInfo != 0;
        return gl2;
    }

    @Override GLGPUInfo[] getPreQualificationFilter() { return null; }
    @Override GLGPUInfo[] getRejectList() { return null; }
    @Override boolean isVsyncSupported() { return false; }
    @Override boolean canPresent(long nativeWindow) { return nativeWindow != 0; }
    @Override int getAdapterCount() { return 1; }
    @Override int getAdapterOrdinal(long screen) { return 0; }
    @Override void updateDeviceDetails(HashMap details) {
        details.put("WaylandEGL", Boolean.TRUE);
    }

    @Override GLPixelFormat createGLPixelFormat(long screen, GLPixelFormat.Attributes attrs) {
        return new GLPixelFormat(screen, attrs);
    }

    @Override GLDrawable createDummyGLDrawable(GLPixelFormat format) {
        return new Drawable(0, format, 0, 0, 0);
    }

    @Override GLDrawable createGLDrawable(long surface, GLPixelFormat format) {
        return createGLDrawable(surface, format, 1, 1);
    }

    @Override GLDrawable createGLDrawable(long surface, GLPixelFormat format, int width, int height) {
        // Give EGL the actual buffer size before it allocates a swapchain.
        long handle = nCreate(context.nativeCtxInfo, surface, width, height);
        if (handle == 0) throw new IllegalStateException("Cannot create Wayland EGL drawable");
        Drawable drawable = new Drawable(surface, format, handle, width, height);
        drawables.add(drawable);
        return drawable;
    }

    @Override GLContext createGLContext(long info) {
        // The probe owns no live GL objects and is not a sharing context.
        return null;
    }

    @Override GLContext createGLContext(GLDrawable dummy, GLPixelFormat format,
                                        GLContext share, boolean vsync) {
        long handle = nOpen(GtkPlatformFactory.getWaylandDisplay());
        if (handle == 0) throw new IllegalStateException("Cannot initialize Wayland EGL context");
        if (requireZink && !isZink(handle)) {
            nClose(handle);
            throw new IllegalStateException("The GTK display did not select Zink");
        }
        context = new Context(handle);
        return context;
    }

    @Override void dispose() {
        if (context != null) {
            // Context teardown unbinds the current surface. A toolkit exit
            // can reach here with stages whose presentables were still live.
            nClose(context.nativeCtxInfo);
            context.nativeCtxInfo = 0;
            context = null;
        }
        for (Drawable drawable : drawables.toArray(Drawable[]::new)) {
            drawable.dispose();
        }
        if (nativeCtxInfo != 0) nClose(nativeCtxInfo);
        nativeCtxInfo = 0;
    }

    private static final class Context extends GLContext {
        Context(long handle) { nativeCtxInfo = handle; }
        @Override long getNativeHandle() { return nativeCtxInfo != 0 ? nHandle(nativeCtxInfo) : 0; }
        @Override void makeCurrent(GLDrawable drawable) {
            if (nativeCtxInfo == 0) throw new IllegalStateException("Wayland EGL context disposed");
            nBind(nativeCtxInfo, drawable.getNativeDrawableInfo());
        }
    }

    private final class Drawable extends GLDrawable {
        private int width;
        private int height;

        Drawable(long surface, GLPixelFormat format, long handle, int width, int height) {
            super(surface, format);
            setNativeDrawableInfo(handle);
            this.width = width;
            this.height = height;
        }

        @Override void resize(int width, int height) {
            if (nativeDrawableInfo != 0 && width > 0 && height > 0
                    && (width != this.width || height != this.height)) {
                nResize(nativeDrawableInfo, width, height);
                this.width = width;
                this.height = height;
            }
        }

        @Override boolean swapBuffers(GLContext ctx) {
            return getNativeWindow() == 0 || (nativeDrawableInfo != 0 && nPresent(nativeDrawableInfo));
        }

        @Override public void dispose() {
            if (nativeDrawableInfo != 0) {
                nRelease(nativeDrawableInfo);
                nativeDrawableInfo = 0;
                drawables.remove(this);
            }
        }
    }
}
