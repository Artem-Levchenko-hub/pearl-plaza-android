package ru.pearl.walk;

public class FootCheck {
    public static void main(String[] args)throws Exception{
        World w=new World(new android.content.Context());Runner r=new Runner(w);
        r.stride=1;r.runBlend=0;r.phase=0;r.heading=0;
        if(FootPlacement.offset(w,r,true,w.floor(r.x,r.z))!=0)throw new AssertionError("flat plaza");
        r.x=-49;r.z=357.83f;r.y=w.floor(r.x,r.z);
        float left=FootPlacement.offset(w,r,true,r.y);
        float right=FootPlacement.offset(w,r,false,r.y);
        if(right-left<.11f||right-left>.27f)throw new AssertionError("tread height "+left+" / "+right);
        r.grounded=false;
        if(FootPlacement.offset(w,r,true,r.y)!=0)throw new AssertionError("airborne");
        System.out.printf("Independent sole heights on canal steps: left %.3f m, right %.3f m.%n",left,right);
    }
}
