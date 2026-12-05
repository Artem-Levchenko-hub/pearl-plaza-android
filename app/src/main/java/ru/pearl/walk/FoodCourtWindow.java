package ru.pearl.walk;

import org.json.JSONArray;

/** One physical bay with independently breakable glazing and preserved framing. */
final class FoodCourtWindow {
    static final float FLOOR_Y=10.2f,BOTTOM_Y=10.416f,SHATTER_SECONDS=1.18f;
    private static final float SKIN=.001f;

    final float left,center,right;
    final float outerLeft,outerCenter,outerRight,innerLeft,innerCenter,innerRight;
    final float headLeft,headCenter,headRight;
    private volatile boolean broken;
    private float shatterAge=SHATTER_SECONDS;

    FoodCourtWindow(JSONArray row)throws Exception{
        left=(float)row.getDouble(0);center=(float)row.getDouble(1);right=(float)row.getDouble(2);
        outerLeft=(float)row.getDouble(3);outerCenter=(float)row.getDouble(4);outerRight=(float)row.getDouble(5);
        innerLeft=(float)row.getDouble(6);innerCenter=(float)row.getDouble(7);innerRight=(float)row.getDouble(8);
        headLeft=(float)row.getDouble(9);headCenter=(float)row.getDouble(10);headRight=(float)row.getDouble(11);
    }

    float innerZ(float x){return profile(x,innerLeft,innerCenter,innerRight);}
    float outerZ(float x){return profile(x,outerLeft,outerCenter,outerRight);}
    float head(float x){return profile(x,headLeft,headCenter,headRight);}
    float paneZ(float x){return outerZ(x)+.13f;}

    private float profile(float x,float a,float b,float c){
        return x<center?b+(x-center)*(b-a)/(center-left):b+(x-center)*(c-b)/(right-center);
    }

    float normalX(float x){
        float slope=x<center?(innerCenter-innerLeft)/(center-left):(innerRight-innerCenter)/(right-center);
        return slope/(float)Math.hypot(slope,1f);
    }
    float normalZ(float x){
        float nx=normalX(x);
        return -(float)Math.sqrt(1f-nx*nx);
    }

    boolean broken(){return broken;}
    float shatterAge(){return shatterAge;}
    void restore(boolean value){broken=value;shatterAge=SHATTER_SECONDS;}
    boolean breakPane(){
        if(broken)return false;
        broken=true;shatterAge=0f;
        return true;
    }
    void advance(float dt){
        if(shatterAge<SHATTER_SECONDS)shatterAge=Math.min(SHATTER_SECONDS,shatterAge+dt);
    }

    boolean withinReach(float x,float y,float z){
        if(Math.abs(y-FLOOR_Y)>.38f||x<left-.25f||x>right+.25f)return false;
        float depth=z-innerZ(x);
        return depth>=-.045f&&depth<=1.55f;
    }

    /** Follow the actual side of the window under the aimed path. */
    float aimX(float x,float z,float directionX,float directionZ){
        return aimX(x,z,directionX,directionZ,1.62f);
    }
    float aimX(float x,float z,float directionX,float directionZ,float reach){
        float nx=normalX(x),nz=normalZ(x);
        float approach=nx*directionX+nz*directionZ;
        if(approach<=.10f)return Float.NaN;
        float t=(z-innerZ(x))*(-nz)/approach;
        return t<-.09f||t>reach?Float.NaN:x+Math.max(0f,t)*directionX;
    }

    boolean fitsWidth(float x,float radius){return x-radius>=left-SKIN&&x+radius<=right+SKIN;}
    private float lintel(float x,float radius){return Math.min(head(x-radius),head(x+radius));}
    private boolean fitsOpening(float x,float radius,float bottom,float top){
        return fitsWidth(x,radius)&&bottom>=BOTTOM_Y-SKIN&&top<=lintel(x,radius)+SKIN;
    }
    boolean threshold(float x,float z,float radius){
        return z>=outerZ(x)-radius*1.06f-.02f&&z<=innerZ(x)+radius*1.06f+.10f;
    }
    boolean permitsPass(float x,float z,float radius,float bottom,float top){
        return broken&&fitsOpening(x,radius,bottom,top)&&threshold(x,z,radius);
    }
    float ceilingAbove(float x,float z,float radius,float fromY){
        if(!broken||!fitsWidth(x,radius)||!threshold(x,z,radius)||fromY<BOTTOM_Y-.16f)
            return Float.POSITIVE_INFINITY;
        float top=lintel(x,radius);
        return top>=fromY-SKIN?top:Float.POSITIVE_INFINITY;
    }

    boolean crosses(float oldX,float oldY,float oldZ,float x,float y,float z,float radius,float height){
        if(!broken)return false;
        float from=oldZ-paneZ(oldX),to=z-paneZ(x);
        if(!(from>=0f&&to<0f))return false;
        float t=from/(from-to);
        float crossingX=oldX+t*(x-oldX),crossingY=oldY+t*(y-oldY);
        return fitsOpening(crossingX,radius,crossingY,crossingY+height);
    }
}
