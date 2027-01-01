#include <jni.h>
#include <EGL/egl.h>

// One process, one offscreen surface. No Wayland or X display.
JNIEXPORT jboolean JNICALL Java_dev_spiral_opt_Offscreen_open(JNIEnv *env, jclass cls) {
    EGLDisplay d=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLConfig config;
    EGLint n, attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
    EGLint size[]={EGL_WIDTH,64,EGL_HEIGHT,32,EGL_NONE};
    if (!eglInitialize(d,NULL,NULL) || !eglBindAPI(EGL_OPENGL_API)
            || !eglChooseConfig(d,attrs,&config,1,&n) || n!=1) return JNI_FALSE;
    EGLSurface s=eglCreatePbufferSurface(d,config,size);
    EGLContext c=eglCreateContext(d,config,EGL_NO_CONTEXT,NULL);
    return s!=EGL_NO_SURFACE && c!=EGL_NO_CONTEXT && eglMakeCurrent(d,s,s,c);
}
