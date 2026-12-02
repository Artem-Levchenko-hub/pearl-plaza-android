package ru.pearl.walk;

import android.content.Context;
import org.json.JSONArray;

/** The lower dining-room panes in the canal-facing arch. */
final class FoodCourtGlass {
    static final float MASK_X=-54f,MASK_Z=378f;
    static final int WEB_LEARNED=1;
    private static final float FLOOR=FoodCourtWindow.FLOOR_Y;
    final FoodCourtWindow[] panes;
    private volatile boolean learned;

    FoodCourtGlass(Context context,boolean installed)throws Exception{
        JSONArray rows=installed?new JSONArray(World.text(context,"food-court-panes.json")):new JSONArray();
        if(rows.length()>30)throw new IllegalArgumentException("Too many dining-room panes for the save mask");
        panes=new FoodCourtWindow[rows.length()];
        for(int i=0;i<panes.length;i++)panes[i]=new FoodCourtWindow(rows.getJSONArray(i));
    }

    boolean learned(){return learned;}
    int snapshot(){
        int mask=learned?WEB_LEARNED:0;
        for(int i=0;i<panes.length;i++)if(panes[i].broken())mask|=2<<i;
        return mask;
    }
    void restore(int mask){
        for(int i=0;i<panes.length;i++)panes[i].restore((mask&(2<<i))!=0);
        learned=(mask&WEB_LEARNED)!=0;
    }

    void advance(float dt){for(FoodCourtWindow pane:panes)pane.advance(dt);}

    FoodCourtWindow findPane(float x,float y,float z,float dx,float dz,boolean aim,boolean broken){
        if(!near(x,y,z)||Math.abs(y-FLOOR)>.38f)return null;
        FoodCourtWindow selected=null;
        float best=Float.POSITIVE_INFINITY;
        for(FoodCourtWindow pane:panes){
            if(pane.broken()!=broken||!pane.withinReach(x,y,z))continue;
            float hit=aim?pane.aimX(x,z,dx,dz):x;
            if(aim&&!pane.fitsWidth(hit,0f))continue;
            float distance=Math.abs(hit-pane.center);
            if(distance<best){best=distance;selected=pane;}
        }
        return selected;
    }

    FoodCourtWindow bladeContact(float x,float y,float z,float radius){
        if(!near(x,y,z)||y<FoodCourtWindow.BOTTOM_Y)return null;
        for(FoodCourtWindow pane:panes){
            if(!pane.broken()&&pane.fitsWidth(x,radius*.45f)&&y<=pane.head(x)
                    &&z>=pane.paneZ(x)-radius&&z<=pane.innerZ(x)+radius*1.06f+.028f)return pane;
        }
        return null;
    }

    boolean wallHull(World.Solid solid){
        for(FoodCourtWindow pane:panes){
            float x=pane.center,z=.5f*(pane.outerCenter+pane.innerCenter);
            if(solid.contains(x,z))return true;
        }
        return false;
    }

    boolean permitsPass(float x,float z,float radius,float bottom,float top){
        if(!near(x,bottom,z))return false;
        for(FoodCourtWindow pane:panes)if(pane.permitsPass(x,z,radius,bottom,top))return true;
        return false;
    }

    boolean mountedApproach(Runner runner,float dx,float dz){
        if(!near(runner.x,runner.y,runner.z)||Math.abs(runner.y-FLOOR)>.28f)return false;
        float drive=(float)Math.hypot(dx,dz);
        if(drive<.10f)return false;
        float reach=Math.max(3.25f,.68f*(float)Math.hypot(runner.vx,runner.vz));
        for(FoodCourtWindow pane:panes){
            float hit=pane.aimX(runner.x,runner.z,dx/drive,dz/drive,reach);
            if(pane.fitsWidth(hit,Runner.MOUNT_RADIUS)
                    &&pane.head(hit)>FoodCourtWindow.BOTTOM_Y+Runner.MOUNT_VAULT_HEIGHT+.23f)return true;
        }
        return false;
    }

    float ceilingAbove(float x,float z,float radius,float fromY){
        float result=Float.POSITIVE_INFINITY;
        if(near(x,fromY,z)){
            for(FoodCourtWindow pane:panes)result=Math.min(result,pane.ceilingAbove(x,z,radius,fromY));
        }
        return result;
    }

    /** Impact can come from the rider or the animal's longer leading footprint. */
    void airborneImpact(Runner runner,float radius,float height,boolean mounted,float dx,float dz){
        if(!near(runner.x,runner.y,runner.z))return;
        float drive=(float)Math.hypot(dx,dz);
        if(drive<.10f)return;
        for(FoodCourtWindow pane:panes){
            float distance=runner.z-pane.innerZ(runner.x);
            float hit=pane.aimX(runner.x,runner.z,dx/drive,dz/drive);
            if(!pane.fitsWidth(hit,Math.min(.28f,radius))||distance<-.03f)continue;
            float nx=pane.normalX(hit),nz=pane.normalZ(hit);
            float relative=runner.vx*nx+runner.vz*nz;
            boolean reaching=distance<=radius+(mounted?.94f:.14f);
            if(!pane.broken()&&reaching&&relative>.48f&&runner.y+height>FoodCourtWindow.BOTTOM_Y+.20f
                    &&runner.y<pane.head(hit)-.15f)pane.breakPane();
            if(!pane.broken()||!reaching)continue;
            // A blocked horizontal probe can eat the outward part of a jump before
            // the feet lift. Keep its impulse after the sole fits beneath the lintel.
            if(pane.fitsWidth(runner.x,radius)&&runner.y>=FoodCourtWindow.BOTTOM_Y-.001f
                    &&runner.y<=FoodCourtWindow.BOTTOM_Y+.31f&&runner.y+height<=pane.head(runner.x)+.001f){
                float push=Math.max(0f,(mounted?2.7f:1.72f)-relative);
                runner.vx+=nx*push;
                runner.vz+=nz*push;
            }
        }
    }

    boolean crosses(float oldX,float oldY,float oldZ,float x,float y,float z,float radius,float height){
        if(!near(x,y,z)&&!near(oldX,oldY,oldZ))return false;
        for(FoodCourtWindow pane:panes){
            if(pane.crosses(oldX,oldY,oldZ,x,y,z,radius,height)){learned=true;return true;}
        }
        return false;
    }

    private static boolean near(float x,float y,float z){
        return x>=-73f&&x<=-36f&&y>=FLOOR-.7f&&y<=13.1f&&z>=371f&&z<=390f;
    }

    /** Compiled with the world shader. Small offsets keep mediump clipping accurate. */
    String shaderCut(){
        StringBuilder code=new StringBuilder("bool foodCourtAperture(vec3 p,float m){\n"
                +" if(p.y<=0. || p.y>=2.618 || p.x< -18. || p.x>17. || abs(p.z)>7.)return false;\n");
        for(FoodCourtWindow pane:panes){
            segment(code,pane.left,pane.center,pane.outerLeft,pane.outerCenter,
                    pane.innerLeft,pane.innerCenter,pane.headLeft,pane.headCenter);
            segment(code,pane.center,pane.right,pane.outerCenter,pane.outerRight,
                    pane.innerCenter,pane.innerRight,pane.headCenter,pane.headRight);
        }
        return code.append(" return false;\n}\n").toString();
    }

    private static void segment(StringBuilder code,float left,float right,float outLeft,float outRight,
                                float inLeft,float inRight,float headLeft,float headRight){
        float distance=right-left;
        code.append(" if(p.x>=").append(left-MASK_X).append(" && p.x<").append(right-MASK_X).append("){\n")
                .append(" float dx=p.x-(").append(left-MASK_X).append(");\n")
                .append(" float face=").append(outLeft-MASK_Z).append("+dx*(").append((outRight-outLeft)/distance).append(");\n")
                .append(" float inner=").append(inLeft-MASK_Z).append("+dx*(").append((inRight-inLeft)/distance).append(");\n")
                .append(" float head=").append(headLeft-FoodCourtWindow.BOTTOM_Y).append("+dx*(")
                .append((headRight-headLeft)/distance).append(");\n")
                .append(" return p.y<head && (m==50. ? abs(p.z-inner)<.037 : p.z>face+.055 && p.z<inner+.095);}\n");
    }
}
