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

#ifndef WIN_GL_DISPATCH_H
#define WIN_GL_DISPATCH_H

// Normally use GDI. A private Mesa OpenGL client library exports its own
// entry points for pixel formats and presentation.
typedef struct {
    int (WINAPI *choosePixelFormat)(HDC, const PIXELFORMATDESCRIPTOR *);
    int (WINAPI *getPixelFormat)(HDC);
    BOOL (WINAPI *setPixelFormat)(HDC, int, const PIXELFORMATDESCRIPTOR *);
    BOOL (WINAPI *swapBuffers)(HDC);
} WinGLDispatch;

extern WinGLDispatch winGL;

// GetDC can refer to a window that already has a pixel format, for
// example when Prism recreates the swap chain for the same HWND.
static __inline BOOL ensureWindowPixelFormat(HDC hdc, int requested) {
    int existing = winGL.getPixelFormat(hdc);
    if (existing != 0) {
        return existing == requested;
    }
    return winGL.setPixelFormat(hdc, requested, NULL);
}

#endif
