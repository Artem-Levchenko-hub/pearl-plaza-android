package ru.pearl.walk;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.ImageView;

public final class WalkActivity extends Activity implements Choreographer.FrameCallback,DisplayManager.DisplayListener {
    private GLSurfaceView surface;
    private Scene scene;
    private Controls controls;
    private AlertDialog panel;
    private boolean active;
    private int longSideLimit,maximumLimit,targetFps,lastCount,fastWindows;
    private int bufferWidth,bufferHeight;
    private long sampleStart;
    private final FrameClock frameClock=new FrameClock();
    private DisplayManager displayManager;
    private void immersive(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);immersive();
        displayManager=(DisplayManager)getSystemService(DISPLAY_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try{scene=new Scene(this,new World(this));}catch(Exception e){throw new IllegalStateException(e);}
        if(state!=null){
            float x=state.getFloat("x",scene.world.spawnX),z=state.getFloat("z",scene.world.spawnZ);
            if(scene.world.walkable(x,z)){scene.runner.x=x;scene.runner.z=z;scene.runner.y=scene.world.floor(x,z);}
            scene.yaw=state.getFloat("yaw",scene.world.spawnYaw);
        }
        FrameLayout root=new FrameLayout(this);
        surface=new GLSurfaceView(this);surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(scene);surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        ActivityManager memory=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        maximumLimit=memory.isLowRamDevice()?960:1920;
        targetFps=memory.isLowRamDevice()?30:60;
        longSideLimit=maximumLimit;
        surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int w=r-l,h=b-t;
            if(w>0&&h>0&&(w!=or-ol||h!=ob-ot)){
                fitSurface(w,h);
            }
        });
        controls=new Controls(this,scene);
        root.addView(surface);root.addView(controls);setContentView(root);
    }
    private void fitSurface(int w,int h){
        if(w<=0||h<=0)return;
        float scale=Math.min(1f,longSideLimit/(float)Math.max(w,h));
        int width=Math.max(1,Math.round(w*scale)),height=Math.max(1,Math.round(h*scale));
        if(width==bufferWidth&&height==bufferHeight)return;
        bufferWidth=width;bufferHeight=height;
        surface.getHolder().setFixedSize(width,height);
    }
    private void nextFrame(){
        Choreographer choreographer=Choreographer.getInstance();
        // Resume and dialog dismissal can both request the next callback.
        // Keep exactly one pending callback; GLSurfaceView coalesces draws while busy.
        choreographer.removeFrameCallback(this);
        if(active&&panel==null)choreographer.postFrameCallback(this);
    }
    private void openPanel(AlertDialog dialog){
        panel=dialog;
        controls.reset();
        Choreographer.getInstance().removeFrameCallback(this);
        dialog.setOnDismissListener(d->{
            if(panel!=dialog)return;
            panel=null;
            scene.release();
            sampleStart=0;frameClock.reset();
            nextFrame();
            immersive();
        });
        dialog.show();
    }
    private void sources(){
        openPanel(new AlertDialog.Builder(this).setTitle("Об участке")
            .setMessage("Петергофское шоссе, 51А. Игровая зона 272 × 186 м.\n\nКарта © участники OpenStreetMap, ODbL 1.0.\nwww.openstreetmap.org/copyright\n\nФотографии Плазы, улицы Адмирала Трибуца и делового центра © Алексей Фёдоров, Wikimedia Commons, 2014. Балконы у Матисова канала © ВикторияКириллова, 2016. Фрагменты фотографий выправлены и наложены на модели зданий. Фототекстуры распространяются под лицензией CC BY-SA 4.0.\nНебо и сканы покрытий — Poly Haven, CC0.\nШаги — swuing и congusbongus, CC BY 3.0. Движение — с адаптацией three.js, MIT.\ncreativecommons.org/licenses/by-sa/4.0/")
            .setPositiveButton("К игре",null).create());
    }
    private void showMap(){
        Bitmap image=Bitmap.createBitmap(680,400,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(image);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        c.scale(2,2);c.translate(202,-333);
        c.drawBitmap(scene.map.bitmap,-340,170,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.9f);p.setColor(0xfff0e8cd);
        Path path=new Path();float[] b=scene.world.boundary;path.moveTo(b[0],b[1]);
        for(int i=2;i<b.length;i+=2)path.lineTo(b[i],b[i+1]);path.close();c.drawPath(path,p);
        p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(8);
        p.setColor(0xff283331);c.drawText("Жемчужная Плаза",-48,419,p);
        p.setColor(0xffffffff);c.drawCircle(scene.hudX,scene.hudZ,3.7f,p);
        p.setColor(0xff247ea5);c.drawCircle(scene.hudX,scene.hudZ,2.4f,p);
        ImageView mapView=new ImageView(this);mapView.setImageBitmap(image);mapView.setAdjustViewBounds(true);
        openPanel(new AlertDialog.Builder(this).setTitle("Район Плазы").setView(mapView)
                .setNeutralButton("Источники",(dlg,id)->sources())
                .setPositiveButton("К игре",null).create());
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        if(scene.ready){b.putFloat("x",scene.hudX);b.putFloat("z",scene.hudZ);b.putFloat("yaw",scene.hudYaw);}
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)immersive();else if(controls!=null)controls.reset();}
    @Override public void onDisplayAdded(int id){}
    @Override public void onDisplayRemoved(int id){}
    @Override public void onDisplayChanged(int id){
        Display display=getWindowManager().getDefaultDisplay();
        if(display.getDisplayId()==id)frameClock.setRefreshRate(display.getRefreshRate());
    }
    @Override protected void onResume(){
        super.onResume();surface.onResume();active=true;sampleStart=0;frameClock.reset();
        displayManager.registerDisplayListener(this,null);
        frameClock.setRefreshRate(getWindowManager().getDefaultDisplay().getRefreshRate());
        nextFrame();
    }
    @Override protected void onPause(){
        active=false;displayManager.unregisterDisplayListener(this);
        Choreographer.getInstance().removeFrameCallback(this);controls.reset();surface.onPause();scene.footfalls.pause();super.onPause();
    }
    @Override protected void onDestroy(){if(scene!=null)scene.footfalls.release();super.onDestroy();}
    @Override public void doFrame(long now){
        if(!active||panel!=null)return;
        if(scene.softwareGpu&&maximumLimit>480){
            maximumLimit=480;longSideLimit=Math.min(longSideLimit,maximumLimit);
            targetFps=Math.min(targetFps,20);
            fitSurface(surface.getWidth(),surface.getHeight());
        }
        if(frameClock.draw(now,targetFps)){
            surface.requestRender();controls.invalidate();
        }
        if(scene.ready){
            if(sampleStart==0){sampleStart=now;lastCount=scene.frames;}
            if(now-sampleStart>3_000_000_000L){
                float fps=(scene.frames-lastCount)*1_000_000_000f/(now-sampleStart);
                int old=longSideLimit;
                if(fps<targetFps*.76f){
                    fastWindows=0;
                    int actualLong=Math.max(surface.getWidth(),surface.getHeight());
                    int floor=scene.softwareGpu?320:854;
                    longSideLimit=Math.max(Math.min(floor,actualLong),(int)(Math.min(actualLong,longSideLimit)*.82));
                    if(old==longSideLimit||longSideLimit<=854)targetFps=Math.min(targetFps,30);
                }else if(fps>targetFps*.94f&&++fastWindows>=4){
                    longSideLimit=Math.min(maximumLimit,longSideLimit+160);fastWindows=0;
                }
                if(old!=longSideLimit)fitSurface(surface.getWidth(),surface.getHeight());
                sampleStart=now;lastCount=scene.frames;
            }
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    static final class Controls extends View{
        final Scene scene;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Typeface bold=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        final Typeface plain=Typeface.create("sans-serif",Typeface.NORMAL);
        final Path arrow=new Path();
        final float density;
        float baseX,baseY,kx,ky,lastX,lastY,stickRadius,jumpX,jumpY,jumpR;
        int moveId=-1,lookId=-1,jumpId=-1;
        int pinchId=-1;
        float previousSpan;
        long firstReady=-1;
        boolean touched;
        Controls(Context context,Scene scene){super(context);this.scene=scene;density=getResources().getDisplayMetrics().density;setFocusable(true);}
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            stickRadius=Math.min(48*density,h*.15f);jumpR=stickRadius*.69f;
            jumpX=w-1.43f*stickRadius;jumpY=h-1.29f*stickRadius;rest();
        }
        void rest(){kx=ky=0;baseX=stickRadius*1.62f;baseY=getHeight()-stickRadius*1.42f;}
        void reset(){moveId=lookId=jumpId=pinchId=-1;previousSpan=0;rest();scene.release();}
        void fill(int color){paint.setStyle(Paint.Style.FILL);paint.setColor(color);}
        void ring(Canvas c,float x,float y,float r,int colour,float width){
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setColor(colour);c.drawCircle(x,y,r,paint);paint.setStyle(Paint.Style.FILL);
        }
        void label(Canvas c,String s,float x,float y,float size,int color,boolean strong,boolean center){
            fill(color);paint.setTypeface(strong?bold:plain);paint.setTextSize(size);paint.setTextAlign(center?Paint.Align.CENTER:Paint.Align.LEFT);c.drawText(s,x,y,paint);
        }
        @Override protected void onDraw(Canvas c){
            float d=density,w=getWidth(),h=getHeight();
            if(!scene.ready){
                c.drawColor(0xff253b40);label(c,"Жемчужная Плаза",w/2,h/2,24*d,0xfff3eee2,true,true);
                label(c,"Загружаем квартал…",w/2,h/2+27*d,13*d,0xffd1d9d2,false,true);return;
            }
            if(firstReady<0)firstReady=SystemClock.uptimeMillis();
            float radarR=Math.min(40*d,h*.095f);
            scene.map.drawRadar(c,radarR+13*d,radarR+12*d,radarR,scene.hudX,scene.hudZ,scene.hudYaw,scene.hudHeading);
            fill(0x862a383a);c.drawRoundRect(w-122*d,13*d,w-14*d,34*d,8*d,8*d,paint);
            label(c,"Карта района  ⓘ",w-68*d,27*d,11*d,0xfff6f3e5,false,true);
            fill(0x63313d3c);c.drawCircle(baseX,baseY,stickRadius,paint);
            ring(c,baseX,baseY,stickRadius,0x94fff9df,1.25f*d);
            fill(0xb5f7f3e0);c.drawCircle(baseX+kx*stickRadius*.68f,baseY+ky*stickRadius*.68f,stickRadius*.31f,paint);
            fill(jumpId>=0?0xb3a9986a:0x90364342);c.drawCircle(jumpX,jumpY,jumpR,paint);
            ring(c,jumpX,jumpY,jumpR,0x9cf4edcf,1.2f*d);
            float u=jumpR*.32f;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.5f*d);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(0xfffbf4d9);
            arrow.reset();arrow.moveTo(jumpX-u,jumpY+.16f*u);arrow.lineTo(jumpX,jumpY-.86f*u);arrow.lineTo(jumpX+u,jumpY+.16f*u);
            c.drawPath(arrow,paint);c.drawLine(jumpX,jumpY-.72f*u,jumpX,jumpY+u,paint);paint.setStyle(Paint.Style.FILL);
            if(scene.atEdge||(!touched&&SystemClock.uptimeMillis()-firstReady<9000)){
                String hint=scene.atEdge?"Граница тестового участка":"Слева — бег     •     Справа — обзор     •     ↑ Прыжок";
                paint.setTypeface(plain);paint.setTextSize(12*d);float half=paint.measureText(hint)/2+12*d;
                fill(0xb02c3939);c.drawRoundRect(w/2-half,h-38*d,w/2+half,h-12*d,12*d,12*d,paint);
                label(c,hint,w/2,h-20*d,12*d,0xfffcf6e7,false,true);
            }
        }
        void move(float x,float y){
            float dx=(x-baseX)/stickRadius,dy=(y-baseY)/stickRadius;
            float len=(float)Math.hypot(dx,dy);
            float scale=Math.max(1,len);kx=dx/scale;ky=dy/scale;
            if(len<.09f)scene.stick(0,0);else scene.stick(kx,-ky);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked(),idx=e.getActionIndex();
            int id=e.getPointerId(idx);float x=e.getX(idx),y=e.getY(idx);
            if(action==MotionEvent.ACTION_CANCEL){reset();return true;}
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
                float radarR=Math.min(40*density,getHeight()*.095f);
                boolean mapTap=Math.hypot(x-radarR-13*density,y-radarR-12*density)<=radarR;
                if(action==MotionEvent.ACTION_DOWN&&(mapTap||x>getWidth()-125*density&&y<42*density)){reset();((WalkActivity)getContext()).showMap();return true;}
                if(Math.hypot(x-jumpX,y-jumpY)<jumpR*1.24f&&jumpId==-1){jumpId=id;scene.jump();}
                else if(x<getWidth()*.47f&&moveId==-1){moveId=id;baseX=x;baseY=y;move(x,y);}
                else if(lookId==-1){lookId=id;lastX=x;lastY=y;}
                else if(x>=getWidth()*.47f&&pinchId==-1){
                    int first=e.findPointerIndex(lookId);
                    if(first>=0){pinchId=id;previousSpan=(float)Math.hypot(x-e.getX(first),y-e.getY(first));}
                }
            }else if(action==MotionEvent.ACTION_MOVE){
                int a=lookId<0?-1:e.findPointerIndex(lookId),b=pinchId<0?-1:e.findPointerIndex(pinchId);
                if(a>=0&&b>=0){
                    float span=(float)Math.hypot(e.getX(a)-e.getX(b),e.getY(a)-e.getY(b));
                    if(previousSpan>6*density)scene.zoom(span/previousSpan);
                    previousSpan=span;
                }
                for(int i=0;i<e.getPointerCount();i++){
                    int ptr=e.getPointerId(i);float xx=e.getX(i),yy=e.getY(i);
                    if(ptr==moveId){move(xx,yy);if(Math.hypot(kx,ky)>.35)touched=true;}
                    if(ptr==lookId){
                        float k=3.4f/Math.max(1,getHeight());
                        if(pinchId==-1)scene.look((xx-lastX)*k,(yy-lastY)*k*.72f);
                        lastX=xx;lastY=yy;
                    }
                }
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
                if(id==moveId){moveId=-1;rest();scene.stick(0,0);}
                if(id==lookId){
                    lookId=pinchId;pinchId=-1;int remaining=lookId<0?-1:e.findPointerIndex(lookId);
                    if(remaining>=0){lastX=e.getX(remaining);lastY=e.getY(remaining);}
                }
                if(id==pinchId)pinchId=-1;
                if(id==jumpId)jumpId=-1;
            }
            return true;
        }
    }
}
