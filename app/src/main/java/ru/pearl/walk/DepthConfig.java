package ru.pearl.walk;

import android.opengl.GLSurfaceView;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLContext;

/** Keep thin reveals, roof edges and lane paint distinct in distant views. */
final class DepthConfig implements GLSurfaceView.EGLConfigChooser {
    private static final int ES2=4,ES3=0x40,CONTEXT_VERSION=0x3098;
    @Override public EGLConfig chooseConfig(EGL10 egl,EGLDisplay display){
        int[] count=new int[1];
        EGLConfig[] result=new EGLConfig[1];
        int[][] formats={{8,8,8,24},{8,8,8,16},{5,6,5,16}};
        for(int[] f:formats){
            // Keep depth/colour priority. Prefer ES3 only within that format,
            // and require ES2 support on the same config for context fallback.
            for(int api:new int[]{ES2|ES3,ES2}){
                int[] attributes={
                    EGL10.EGL_SURFACE_TYPE,EGL10.EGL_WINDOW_BIT,
                    EGL10.EGL_RENDERABLE_TYPE,api,
                    EGL10.EGL_RED_SIZE,f[0],EGL10.EGL_GREEN_SIZE,f[1],EGL10.EGL_BLUE_SIZE,f[2],
                    EGL10.EGL_DEPTH_SIZE,f[3],EGL10.EGL_NONE
                };
                if(egl.eglChooseConfig(display,attributes,result,1,count)&&count[0]>0)return result[0];
                // Older EGL implementations may reject the ES3 config bit.
                egl.eglGetError();
            }
        }
        throw new IllegalStateException("No GLES2 window surface with a depth buffer");
    }
    static final class ContextFactory implements GLSurfaceView.EGLContextFactory {
        @Override public EGLContext createContext(EGL10 egl,EGLDisplay display,EGLConfig config){
            int[] bits=new int[1];
            if(egl.eglGetConfigAttrib(display,config,EGL10.EGL_RENDERABLE_TYPE,bits)){
                if((bits[0]&ES3)!=0){
                    EGLContext context=egl.eglCreateContext(display,config,EGL10.EGL_NO_CONTEXT,
                            new int[]{CONTEXT_VERSION,3,EGL10.EGL_NONE});
                    if(context!=null&&context!=EGL10.EGL_NO_CONTEXT)return context;
                    egl.eglGetError();
                }
            }else egl.eglGetError();
            return egl.eglCreateContext(display,config,EGL10.EGL_NO_CONTEXT,
                    new int[]{CONTEXT_VERSION,2,EGL10.EGL_NONE});
        }
        @Override public void destroyContext(EGL10 egl,EGLDisplay display,EGLContext context){
            egl.eglDestroyContext(display,context);
        }
    }
}
