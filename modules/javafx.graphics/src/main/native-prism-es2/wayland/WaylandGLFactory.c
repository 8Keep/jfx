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

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <jni.h>
#include "../PrismES2Defs.h"
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <wayland-client.h>
#include <wayland-egl.h>
#include "com_sun_prism_es2_WaylandGLFactory.h"

typedef struct {
    ContextInfo gl; // Must come first: GLContext.c consumes this as ContextInfo*.
    EGLDisplay display;
    EGLContext context;
    EGLConfig config;
} WaylandContext;

typedef struct {
    EGLDisplay display;
    EGLSurface surface;
    struct wl_egl_window *window;
    int swapIntervalSet;
} WaylandDrawable;

static void releaseContext(WaylandContext *ctx, int terminate) {
    if (ctx->display != EGL_NO_DISPLAY) {
        if (ctx->context != EGL_NO_CONTEXT) {
            if (eglGetCurrentContext() == ctx->context) {
                eglMakeCurrent(ctx->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            }
            eglDestroyContext(ctx->display, ctx->context);
            ctx->context = EGL_NO_CONTEXT;
        }
        // Only the probe owns its display. GTK may also be using EGL.
        if (terminate) eglTerminate(ctx->display);
        ctx->display = EGL_NO_DISPLAY;
    }
}

static void destroyContext(WaylandContext *ctx) {
    free(ctx->gl.versionStr);
    free(ctx->gl.vendorStr);
    free(ctx->gl.rendererStr);
    free(ctx->gl.glExtensionStr);
    free(ctx);
}

static WaylandContext *openContext(struct wl_display *display, int probe) {
    if (!display) return NULL;
    WaylandContext *ctx = calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    const EGLint attrs[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        // Otherwise eglSwapInterval(0) can silently be clamped to one. A
        // compositor need never send frame callbacks for an occluded window.
        EGL_MIN_SWAP_INTERVAL, 0,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE
    };
    EGLint count;
    const char *problem = "initializing the display";
    ctx->display = eglGetPlatformDisplay(EGL_PLATFORM_WAYLAND_KHR, display, NULL);
    if (ctx->display == EGL_NO_DISPLAY || !eglInitialize(ctx->display, NULL, NULL)) goto fail;
    problem = "selecting desktop OpenGL";
    if (!eglBindAPI(EGL_OPENGL_API)) goto fail;
    problem = "selecting an RGBA window config supporting swap interval zero";
    if (!eglChooseConfig(ctx->display, attrs, &ctx->config, 1, &count) || count == 0) goto fail;
    problem = "creating a surfaceless OpenGL context";
    ctx->context = eglCreateContext(ctx->display, ctx->config, EGL_NO_CONTEXT, NULL);
    if (ctx->context == EGL_NO_CONTEXT ||
            !eglMakeCurrent(ctx->display, EGL_NO_SURFACE, EGL_NO_SURFACE, ctx->context)) goto fail;

    const char *version = (const char *) glGetString(GL_VERSION);
    const char *vendor = (const char *) glGetString(GL_VENDOR);
    const char *renderer = (const char *) glGetString(GL_RENDERER);
    const char *extensions = (const char *) glGetString(GL_EXTENSIONS);
    problem = "reading the OpenGL compatibility profile";
    if (!version || !vendor || !renderer || !extensions) goto fail;
    ContextInfo *gl = &ctx->gl;
    // The window framebuffer is populated from Prism's persistent FBO.
    // Function lookup alone can return dispatch stubs for unsupported GL
    // operations. Check the actual capabilities before choosing the pipeline.
    problem = "checking OpenGL 2.1 and framebuffer object support";
    if (sscanf(version, "%d.%d", &gl->versionNumbers[0], &gl->versionNumbers[1]) != 2
            || gl->versionNumbers[0] < 2
            || (gl->versionNumbers[0] == 2 && (gl->versionNumbers[1] < 1
                    || !isExtensionSupported(extensions, "GL_ARB_framebuffer_object")))
            || !isExtensionSupported(extensions, "GL_ARB_pixel_buffer_object")) goto fail;

    // Validate on the temporary connection as well as the Glass connection:
    // software fallback can only be selected during the initial probe.
    problem = initLinuxGLFunctions(gl, eglGetProcAddress);
    if (problem) goto fail;
    problem = "copying OpenGL driver information";
    gl->versionStr = strdup(version);
    gl->vendorStr = strdup(vendor);
    gl->rendererStr = strdup(renderer);
    gl->glExtensionStr = strdup(extensions);
    if (!gl->versionStr || !gl->vendorStr || !gl->rendererStr || !gl->glExtensionStr) goto fail;
    gl->gl2 = JNI_TRUE;
    if (probe) {
        releaseContext(ctx, 1);
    } else {
        initState(gl);
    }
    return ctx;

fail:
    fprintf(stderr, "Prism: Wayland EGL initialization failed at %s\n", problem);
    releaseContext(ctx, probe);
    destroyContext(ctx);
    return NULL;
}

JNIEXPORT jlong JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nProbe(JNIEnv *env, jclass cls) {
    // wl_display_connect consumes WAYLAND_SOCKET if a launcher supplied an
    // existing connection. Leave its one protocol stream untouched for GTK.
    if (getenv("WAYLAND_SOCKET")) {
        fprintf(stderr, "Prism: Wayland EGL requires a separate probe connection; "
                        "reserving WAYLAND_SOCKET for GTK\n");
        return 0;
    }
    struct wl_display *display = wl_display_connect(NULL);
    if (!display) return 0;
    WaylandContext *probe = openContext(display, 1);
    wl_display_disconnect(display);
    return ptr_to_jlong(probe);
}

JNIEXPORT jlong JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nOpen
        (JNIEnv *env, jclass cls, jlong display) {
    return ptr_to_jlong(openContext(jlong_to_ptr(display), 0));
}

JNIEXPORT void JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nClose
        (JNIEnv *env, jclass cls, jlong handle) {
    WaylandContext *ctx = jlong_to_ptr(handle);
    releaseContext(ctx, 0);
    destroyContext(ctx);
}

JNIEXPORT jlong JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nHandle
        (JNIEnv *env, jclass cls, jlong handle) {
    WaylandContext *ctx = jlong_to_ptr(handle);
    return ptr_to_jlong(ctx->context);
}

static void releaseDrawable(WaylandDrawable *d) {
    if (d->surface != EGL_NO_SURFACE) eglDestroySurface(d->display, d->surface);
    if (d->window) wl_egl_window_destroy(d->window);
    free(d);
}

JNIEXPORT jlong JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nCreate
        (JNIEnv *env, jclass cls, jlong handle, jlong surface, jint width, jint height) {
    WaylandContext *ctx = jlong_to_ptr(handle);
    if (!ctx || !surface || width <= 0 || height <= 0) return 0;
    WaylandDrawable *d = calloc(1, sizeof(*d));
    if (!d) return 0;
    // Glass manages the subsurface and its position on the GTK thread.
    d->display = ctx->display;
    d->window = wl_egl_window_create(jlong_to_ptr(surface), width, height);
    if (!d->window) goto fail;
    d->surface = eglCreatePlatformWindowSurface(ctx->display, ctx->config, d->window, NULL);
    if (d->surface == EGL_NO_SURFACE) goto fail;
    return ptr_to_jlong(d);

fail:
    releaseDrawable(d);
    return 0;
}

JNIEXPORT void JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nResize
        (JNIEnv *env, jclass cls, jlong handle, jint width, jint height) {
    WaylandDrawable *d = jlong_to_ptr(handle);
    wl_egl_window_resize(d->window, width, height, 0, 0);
}

JNIEXPORT void JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nBind
        (JNIEnv *env, jclass cls, jlong handle, jlong drawable) {
    WaylandContext *ctx = jlong_to_ptr(handle);
    WaylandDrawable *d = jlong_to_ptr(drawable);
    EGLSurface surface = d ? d->surface : EGL_NO_SURFACE;
    // Prism invalidates its cached drawable after every presentation.
    // Rebinding the same surface can force work in the driver.
    if ((eglGetCurrentContext() != ctx->context || eglGetCurrentSurface(EGL_DRAW) != surface)
            && !eglMakeCurrent(ctx->display, surface, surface, ctx->context)) {
        jclass error = (*env)->FindClass(env, "java/lang/IllegalStateException");
        if (error) (*env)->ThrowNew(env, error, "eglMakeCurrent failed");
        return;
    }
    if (d && !d->swapIntervalSet) {
        if (!eglSwapInterval(ctx->display, 0)) {
            jclass error = (*env)->FindClass(env, "java/lang/IllegalStateException");
            if (error) (*env)->ThrowNew(env, error, "Could not disable EGL swap interval");
            return;
        }
        d->swapIntervalSet = 1;
    }
}

JNIEXPORT jboolean JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nPresent
        (JNIEnv *env, jclass cls, jlong handle) {
    WaylandDrawable *d = jlong_to_ptr(handle);
    return eglSwapBuffers(d->display, d->surface) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_sun_prism_es2_WaylandGLFactory_nRelease
        (JNIEnv *env, jclass cls, jlong handle) {
    releaseDrawable(jlong_to_ptr(handle));
}
