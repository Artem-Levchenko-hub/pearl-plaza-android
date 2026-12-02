package ru.pearl.walk;

import static android.view.KeyEvent.*;

/** Hardware keyboard state for the scene and right-button mouse drag for the window. */
final class DesktopInput {
    private static final int W=1, A=2, S=4, D=8, SHIFT_LEFT=16, SHIFT_RIGHT=32;
    static final int INTERACT=64;
    private static final int GUARD=128;
    private static final int WEB=256;
    private static final float WALK_STICK=.70f, DIAGONAL=.7071068f;

    private int held;

    static int button(int keyCode){
        switch(keyCode){
            case KEYCODE_W: return W;
            case KEYCODE_A: return A;
            case KEYCODE_S: return S;
            case KEYCODE_D: return D;
            case KEYCODE_SHIFT_LEFT: return SHIFT_LEFT;
            case KEYCODE_SHIFT_RIGHT: return SHIFT_RIGHT;
            case KEYCODE_E: return INTERACT;
            case KEYCODE_G: return GUARD;
            case KEYCODE_T: return WEB;
            default: return 0;
        }
    }

    /** Returns true only for the first non-repeat key down in the current input session. */
    boolean press(int button,int repeatCount){
        if(button==0||repeatCount!=0||down(button))return false;
        held|=button;
        return true;
    }

    void release(int button){held&=~button;}
    void reset(){held=0;}
    boolean moving(){return down(W|A|S|D);}
    boolean braking(){return down(W)&&down(S);}
    boolean interacting(){return down(INTERACT);}
    boolean guarding(){return down(GUARD);}
    boolean webHeld(){return down(WEB);}

    float lateral(boolean driving){
        int turn=axis(D,A);
        return driving?turn:turn*walkingScale(turn,axis(W,S));
    }

    float forward(boolean driving){
        int motion=axis(W,S);
        return driving?motion:motion*walkingScale(axis(D,A),motion);
    }

    private boolean down(int button){return (held&button)!=0;}
    private int axis(int positive,int negative){return (down(positive)?1:0)-(down(negative)?1:0);}

    private float walkingScale(int x,int y){
        float speed=down(SHIFT_LEFT|SHIFT_RIGHT)?1f:WALK_STICK;
        return x!=0&&y!=0?speed*DIAGONAL:speed;
    }

    /** An absolute-coordinate fallback that works even on devices without mouse capture. */
    static final class MouseDrag {
        private boolean dragging,canceled;
        private float lastX,lastY,dx,dy;

        boolean update(boolean secondary,boolean down,boolean moved,float x,float y){
            dx=dy=0;
            if(!secondary){
                boolean consumed=dragging||canceled;
                reset();
                return consumed;
            }
            if(canceled)return true;
            if(!dragging){
                if(!down)return false;
                dragging=true;
                lastX=x;lastY=y;
            }else if(moved){
                dx=x-lastX;dy=y-lastY;
                lastX=x;lastY=y;
            }
            return true;
        }

        boolean cancel(){
            if(!dragging)return false;
            dragging=false;canceled=true;dx=dy=0;
            return true;
        }

        void reset(){dragging=canceled=false;dx=dy=0;}
        float dx(){return dx;}
        float dy(){return dy;}
    }
}
