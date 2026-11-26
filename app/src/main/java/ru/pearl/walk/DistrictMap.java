package ru.pearl.walk;

import android.content.Context;
import android.graphics.*;
import java.io.*;

/** Each pixel represents one metre east/south, origin (-340,170). */
final class DistrictMap {
    final Bitmap bitmap;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path clip=new Path(),arrow=new Path();
    DistrictMap(Context context)throws IOException {
        try(InputStream is=context.getAssets().open("district.png")){
            bitmap=BitmapFactory.decodeStream(is);
        }
        if(bitmap==null)throw new IOException("district.png");
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        arrow.moveTo(0,-1);arrow.lineTo(.70f,.75f);arrow.lineTo(0,.43f);arrow.lineTo(-.70f,.75f);arrow.close();
    }
    boolean grass(float x,float z){
        int ix=Math.round(x+340),iz=Math.round(z-170);
        if(ix<0||iz<0||ix>=bitmap.getWidth()||iz>=bitmap.getHeight())return false;
        return (bitmap.getPixel(ix,iz)&0xffffff)==0x4d7753;
    }
    void drawRadar(Canvas c,float cx,float cy,float r,float x,float z,float yaw,float heading){
        paint.setColor(0xd91c2628);c.drawCircle(cx,cy,r+2.5f,paint);
        c.save();clip.rewind();clip.addCircle(cx,cy,r,Path.Direction.CW);c.clipPath(clip);
        c.translate(cx,cy);float scale=r/52;c.scale(scale,scale);
        c.rotate(-(float)Math.toDegrees(yaw));paint.setColor(0xffffffff);
        c.drawBitmap(bitmap,-340-x,170-z,paint);
        c.rotate((float)Math.toDegrees(heading));c.scale(5.1f,5.1f);
        paint.setColor(0xff172d37);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.38f);c.drawPath(arrow,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xfffff5cc);c.drawPath(arrow,paint);c.restore();
    }
}
