package ru.pearl.walk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

/** Local footsteps, combat and collision sounds share a bounded playback pool. */
final class GameAudio {
    private static final int FIRST_IMPACT = 8;
    private static final int FIRST_VLAD_VOICE = 11;
    private static final int BLADE_SWEEP = 17, BLADE_CONTACT = 18;
    private final SoundPool pool;
    private final int[] sounds;
    private volatile int loaded;
    private volatile int vladStream;
    private int nextSample, previousHalf;
    private boolean previousGround=true;
    GameAudio(Context context){
        AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        pool=new SoundPool.Builder().setMaxStreams(5).setAudioAttributes(attributes).build();
        int[] ids={R.raw.boots_0,R.raw.boots_1,R.raw.boots_2,R.raw.boots_3,
                R.raw.grass_0,R.raw.grass_1,R.raw.grass_2,R.raw.grass_3,
                R.raw.impact_car,R.raw.impact_post,R.raw.impact_facade,
                R.raw.vlad_crowd_0,R.raw.vlad_crowd_1,R.raw.vlad_crowd_2,R.raw.vlad_crowd_3,R.raw.vlad_crowd_4,
                R.raw.vlad_girl_help,R.raw.tide_sweep,R.raw.tide_contact};
        sounds=new int[ids.length];
        pool.setOnLoadCompleteListener((p,id,status)->{
            if(status!=0)return;
            for(int i=0;i<sounds.length;i++){
                if(sounds[i]==id){loaded|=1<<i;return;}
            }
        });
        for(int i=0;i<ids.length;i++)sounds[i]=pool.load(context,ids[i],1);
    }
    void footsteps(Runner r,DistrictMap map){
        int half=(int)Math.floor(r.phase/Math.PI);
        boolean landing=r.grounded&&!previousGround;
        boolean strike=r.grounded&&!r.fallen&&r.speed>.22f&&half!=previousHalf;
        previousHalf=half;previousGround=r.grounded;
        if(!landing&&!strike)return;
        int start=map.grass(r.x,r.z)?4:0;
        int sequence=nextSample++;
        float gain=landing?Math.min(.82f,.30f+.06f*r.landingImpact):.22f+.27f*r.runBlend;
        float rate=.94f+.025f*((sequence*3)%5)+.06f*r.runBlend;
        play(start+(sequence+(sequence/4)*3)%4,gain,gain,1,landing?rate*.87f:rate);
    }
    int impact(ImpactEffects.Surface surface,float left,float right,float rate){
        return play(FIRST_IMPACT+surface.ordinal(),left,right,2,rate);
    }
    void bladeSweep(boolean left){
        play(BLADE_SWEEP,left?.60f:.47f,left?.47f:.60f,2,left?1.09f:1f);
    }
    void bladeContact(){
        play(BLADE_CONTACT,.61f,.61f,3,1f);
    }
    void meleeContact(){
        play(FIRST_IMPACT,.38f,.38f,3,1.38f);
    }
    void vladVoice(int cue,float left,float right){
        stopVladVoice();
        vladStream=play(FIRST_VLAD_VOICE+cue,left,right,3,1f);
    }
    void stopVladVoice(){
        if(vladStream==0)return;
        pool.stop(vladStream);
        vladStream=0;
    }
    private int play(int sample,float left,float right,int priority,float rate){
        if((loaded&(1<<sample))==0)return 0;
        return pool.play(sounds[sample],left,right,priority,0,rate);
    }
    void pause(){stopVladVoice();pool.autoPause();}
    void release(){pool.release();}
}
