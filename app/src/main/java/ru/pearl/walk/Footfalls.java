package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

/** Contact-synchronised, local shoe recordings. No playback loop or network. */
final class Footfalls {
    private final SoundPool pool;
    private final int[][] sounds=new int[2][4];
    private volatile int ready;
    private int nextSample, previousHalf;
    private boolean previousGround=true;
    Footfalls(Context context){
        AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        pool=new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build();
        pool.setOnLoadCompleteListener((p,id,status)->{if(status==0)ready++;});
        int[][] ids={{R.raw.boots_0,R.raw.boots_1,R.raw.boots_2,R.raw.boots_3},
                {R.raw.grass_0,R.raw.grass_1,R.raw.grass_2,R.raw.grass_3}};
        for(int row=0;row<2;row++)for(int i=0;i<4;i++)sounds[row][i]=pool.load(context,ids[row][i],1);
    }
    void update(Runner r,DistrictMap map){
        int half=(int)Math.floor(r.phase/Math.PI);
        boolean landing=r.grounded&&!previousGround;
        boolean strike=r.grounded&&!r.fallen&&r.speed>.22f&&half!=previousHalf;
        previousHalf=half;previousGround=r.grounded;
        if(ready<8||(!landing&&!strike))return;
        int set=map.grass(r.x,r.z)?1:0;
        int sequence=nextSample++;
        float gain=landing?Math.min(.82f,.30f+.06f*r.landingImpact):.22f+.27f*r.runBlend;
        float rate=.94f+.025f*((sequence*3)%5)+.06f*r.runBlend;
        pool.play(sounds[set][(sequence+(sequence/4)*3)%4],gain,gain,1,0,landing?rate*.87f:rate);
    }
    void pause(){pool.autoPause();}
    void release(){pool.release();}
}
