package ru.pearl.walk;

import android.opengl.GLSurfaceView;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

/** Keep thin reveals, roof edges and lane paint distinct in distant views. */
final class DepthConfig implements GLSurfaceView.EGLConfigChooser {
    @Override public EGLConfig chooseConfig(EGL10 egl,EGLDisplay display){
        int[] count=new int[1];
        EGLConfig[] result=new EGLConfig[1];
        int[][] formats={{8,8,8,24},{8,8,8,16},{5,6,5,16}};
        for(int[] f:formats){
            int[] attributes={
                EGL10.EGL_SURFACE_TYPE,EGL10.EGL_WINDOW_BIT,
                EGL10.EGL_RENDERABLE_TYPE,4, // EGL_OPENGL_ES2_BIT
                EGL10.EGL_RED_SIZE,f[0],EGL10.EGL_GREEN_SIZE,f[1],EGL10.EGL_BLUE_SIZE,f[2],
                EGL10.EGL_DEPTH_SIZE,f[3],EGL10.EGL_NONE
            };
            if(egl.eglChooseConfig(display,attributes,result,1,count)&&count[0]>0)return result[0];
        }
        throw new IllegalStateException("No GLES2 window surface with a depth buffer");
    }
}
