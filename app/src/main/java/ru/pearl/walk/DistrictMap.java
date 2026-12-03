package ru.pearl.walk;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/** Offline map in the same east/south metre coordinates as World. */
final class DistrictMap {
    private final Bitmap bitmap;
    private final float originX,originZ;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path clip=new Path(),arrow=new Path(),outline=new Path(),outside=new Path();
    private float[] tracedBoundary;

    DistrictMap(Context context)throws IOException {
        try(InputStream stream=context.getAssets().open("district.png")){
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            bitmap=BitmapFactory.decodeStream(stream,null,options);
        }
        if(bitmap==null)throw new IOException("district.png");
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        float left,top;
        try{
            JSONArray origin=new JSONObject(World.text(context,"district.json")).getJSONArray("origin");
            left=origin.getInt(0);top=origin.getInt(1);
        }catch(FileNotFoundException legacy){
            if(bitmap.getWidth()!=560||bitmap.getHeight()!=480)throw legacy;
            left=-340;top=170;
        }catch(JSONException malformed){
            throw new IOException("district.json",malformed);
        }
        originX=left;originZ=top;
        arrow.moveTo(0,-1);arrow.lineTo(.70f,.75f);arrow.lineTo(0,.43f);arrow.lineTo(-.70f,.75f);arrow.close();
    }

    boolean grass(float x,float z){
        int ix=Math.round(x-originX),iz=Math.round(z-originZ);
        if(ix<0||iz<0||ix>=bitmap.getWidth()||iz>=bitmap.getHeight())return false;
        return (bitmap.getPixel(ix,iz)&0xffffff)==0x4d7753;
    }

    private void drawGround(Canvas canvas,float[] boundary,float lineWidth,boolean drawBoundary){
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xffffffff);
        canvas.drawBitmap(bitmap,originX,originZ,paint);
        if(!drawBoundary)return;
        if(tracedBoundary!=boundary){
            outline.rewind();
            outline.moveTo(boundary[0],boundary[1]);
            for(int i=2;i<boundary.length;i+=2)outline.lineTo(boundary[i],boundary[i+1]);
            outline.close();tracedBoundary=boundary;
            outside.rewind();outside.setFillType(Path.FillType.EVEN_ODD);
            outside.addRect(originX,originZ,originX+bitmap.getWidth(),originZ+bitmap.getHeight(),Path.Direction.CW);
            outside.addPath(outline);
        }
        paint.setColor(0x971c2828);canvas.drawPath(outside,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(lineWidth*2.2f);paint.setColor(0xff4a5653);canvas.drawPath(outline,paint);
        paint.setStrokeWidth(lineWidth);paint.setColor(0xfff3e9bb);canvas.drawPath(outline,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPlayer(Canvas canvas,float x,float z,float heading,float size,int color){
        canvas.save();canvas.translate(x,z);canvas.rotate((float)Math.toDegrees(heading));canvas.scale(size,size);
        paint.setColor(0xff172d37);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.42f);
        canvas.drawPath(arrow,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(color);canvas.drawPath(arrow,paint);
        canvas.restore();
    }

    void drawRadar(Canvas canvas,float cx,float cy,float radius,float x,float z,float yaw,float heading,float[] boundary,
                   TerritorySystem territories,BirthdayScenario.Stage objective,float markX,float markZ,
                   NpcSystem.GuideView guide){
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xd91c2628);canvas.drawCircle(cx,cy,radius+2.5f,paint);
        canvas.save();clip.rewind();clip.addCircle(cx,cy,radius,Path.Direction.CW);canvas.clipPath(clip);
        canvas.translate(cx,cy);float scale=radius/52;canvas.scale(scale,scale);
        canvas.rotate(-(float)Math.toDegrees(yaw));canvas.translate(-x,-z);
        // Include the antialiased outer stroke in the circular radar's reach.
        // In the district interior the mask and both strokes are fully clipped.
        boolean border=World.near(boundary,x,z,(radius+4)/scale)||!World.inside(boundary,x,z);
        drawGround(canvas,boundary,1.2f/scale,border);
        drawTerritories(canvas,territories,3.7f,false);
        drawBirthdayGoal(canvas,objective,3.8f,false,markX,markZ);
        drawGuide(canvas,guide,4.3f,false);
        drawPlayer(canvas,x,z,heading,5.1f,0xfffff5cc);
        canvas.restore();
    }

    View overview(Context context,float[] boundary,float x,float z,float heading,TerritorySystem territories,
                  BirthdayScenario.Stage objective,float markX,float markZ,NpcSystem.GuideView guide){
        return new Overview(context,boundary,x,z,heading,territories,objective,markX,markZ,guide);
    }

    private void drawGuide(Canvas canvas,NpcSystem.GuideView guide,float size,boolean names){
        if(guide==null)return;
        NpcNavigation.Destination target=guide.destination;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xff123e46);
        canvas.drawCircle(guide.markerX,guide.markerZ,size,paint);
        paint.setColor(0xff9cf3ff);
        canvas.drawCircle(guide.markerX,guide.markerZ,size*.69f,paint);
        if(names){
            paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(size*1.8f);
            String label=guide.markerX!=target.x||guide.markerZ!=target.z?"Посадка":target.label;
            canvas.drawText(label,guide.markerX,guide.markerZ-size*1.6f,paint);
        }
    }

    private void drawBirthdayGoal(Canvas canvas,BirthdayScenario.Stage objective,float size,boolean label,float markX,float markZ){
        if(!objective.hasMarker())return;
        boolean tracking=objective.chasingMark()&&Float.isFinite(markX)&&Float.isFinite(markZ);
        float x=tracking?markX:objective.x,z=tracking?markZ:objective.z;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xff452f25);
        canvas.drawCircle(x,z,size,paint);
        paint.setColor(0xffffcd76);
        canvas.drawCircle(x,z,size*.70f,paint);
        if(label){
            paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(size*1.8f);
            canvas.drawText(objective.marker,x,z-size*1.55f,paint);
        }
    }

    private void drawTerritories(Canvas canvas,TerritorySystem territories,float size,boolean names){
        if(territories==null)return;
        for(int i=0;i<TerritorySystem.count();i++){
            TerritorySystem.Site site=TerritorySystem.site(i);
            boolean owned=territories.stage(i)==TerritorySystem.Stage.CAPTURED;
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xfff3eee3);
            canvas.drawCircle(site.x,site.z,size,paint);
            paint.setColor(owned?TerritorySystem.CAPTURED_COLOR:site.color);
            canvas.drawCircle(site.x,site.z,size*.73f,paint);
            if(names){
                String name=owned?TerritorySystem.CAPTURED_NAME:site.name;
                paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(size*1.8f);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(size*.35f);paint.setColor(0xff273536);
                canvas.drawText(name,site.x,site.z+size*2.9f,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xfffff5df);
                canvas.drawText(name,site.x,site.z+size*2.9f,paint);
            }
        }
    }

    private final class Overview extends View {
        private final float[] boundary;
        private final TerritorySystem territories;
        private final BirthdayScenario.Stage objective;
        private final NpcSystem.GuideView guide;
        private final float x,z,heading,density,markX,markZ;
        private final ScaleGestureDetector detector;
        private float centreX=originX+bitmap.getWidth()/2f,centreZ=originZ+bitmap.getHeight()/2f;
        private float zoom=1,fit,lastX,lastY;

        Overview(Context context,float[] boundary,float x,float z,float heading,TerritorySystem territories,
                 BirthdayScenario.Stage objective,float markX,float markZ,NpcSystem.GuideView guide){
            super(context);
            this.boundary=boundary;this.x=x;this.z=z;this.heading=heading;
            this.territories=territories;this.objective=objective;
            this.markX=markX;this.markZ=markZ;
            this.guide=guide;
            density=getResources().getDisplayMetrics().density;
            setContentDescription("Карта района, текущее положение и направление обозначены стрелкой. Два пальца изменяют масштаб.");
            detector=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector event){
                    if(fit<=0)return false;
                    float next=Math.max(1,Math.min(8,zoom*event.getScaleFactor()));
                    float shift=(1/zoom-1/next)/fit;
                    centreX+=(event.getFocusX()-getWidth()/2f)*shift;
                    centreZ+=(event.getFocusY()-getHeight()/2f)*shift;
                    zoom=next;constrain();invalidate();return true;
                }
            });
        }

        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int desiredW=getResources().getDisplayMetrics().widthPixels;
            int desiredH=Math.round(getResources().getDisplayMetrics().heightPixels*.57f);
            setMeasuredDimension(resolveSize(desiredW,widthSpec),resolveSize(desiredH,heightSpec));
        }

        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            fit=Math.min((w-6*density)/bitmap.getWidth(),(h-4*density)/bitmap.getHeight());
            constrain();
        }

        private float clampCentre(float value,float start,float size,float screen){
            float margin=Math.min(size/2,screen/(2*fit*zoom));
            return Math.max(start+margin,Math.min(start+size-margin,value));
        }

        private void constrain(){
            if(fit<=0)return;
            centreX=clampCentre(centreX,originX,bitmap.getWidth(),getWidth());
            centreZ=clampCentre(centreZ,originZ,bitmap.getHeight(),getHeight());
        }

        @Override protected void onDraw(Canvas canvas){
            if(fit<=0)return;
            canvas.drawColor(0xff33413f);
            float scale=fit*zoom,unit=density/scale;
            canvas.save();canvas.translate(getWidth()/2f,getHeight()/2f);canvas.scale(scale,scale);
            canvas.translate(-centreX,-centreZ);
            drawGround(canvas,boundary,1.15f*unit,true);
            paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(10.5f*unit);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.3f*unit);paint.setColor(0xff283431);
            canvas.drawText("Плаза",-48,419,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xfffff2ca);canvas.drawText("Плаза",-48,419,paint);
            drawTerritories(canvas,territories,5.4f*unit,true);
            drawBirthdayGoal(canvas,objective,5.4f*unit,true,markX,markZ);
            drawGuide(canvas,guide,5.4f*unit,true);
            drawPlayer(canvas,x,z,heading,6.1f*unit,0xffa6edff);
            canvas.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent event){
            detector.onTouchEvent(event);
            float px=event.getX(),py=event.getY();
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_MOVE:
                    if(event.getPointerCount()==1&&zoom>1&&fit>0){
                        centreX-=(px-lastX)/(fit*zoom);centreZ-=(py-lastY)/(fit*zoom);constrain();invalidate();
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    // Continue panning from the finger still touching the map.
                    int remaining=event.getActionIndex()==0?1:0;
                    px=event.getX(remaining);py=event.getY(remaining);break;
                case MotionEvent.ACTION_UP:performClick();break;
            }
            lastX=px;lastY=py;return true;
        }

        @Override public boolean performClick(){super.performClick();return true;}
    }
}
