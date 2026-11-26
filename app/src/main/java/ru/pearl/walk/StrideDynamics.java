package ru.pearl.walk;

/**
 * Active compliant legs, expressed per unit body mass. Contact windows follow
 * the same left-strike/right-strike cycle as the captured animation. The legs
 * apply a finite normal force; COM position is never assigned a gait waveform.
 * When neither shoe supports the body, only gravity changes its vertical speed.
 */
final class StrideDynamics {
    static final float GRAVITY=9.81f;
    // Retargeted CMU 16_15 and 16_45: full left-to-left travel, not one step.
    static final float WALK_LENGTH=1.2268167f,RUN_LENGTH=2.6736674f;
    static final float WALK_SPEED=1.05156f,RUN_SPEED=3.81952f;
    static final float WALK_DUTY_LEFT=.6438356164f,WALK_DUTY_RIGHT=.6567164179f;
    static final float WALK_DUTY=(WALK_DUTY_LEFT+WALK_DUTY_RIGHT)*.5f,RUN_DUTY=.285714285714f;
    private static final float TWO_PI=(float)(2*Math.PI);
    private static final float LEG_STIFFNESS=80,LEG_DAMPING=15,MAX_NORMAL=4;
    float offset,velocity,normalForce=1,duty=WALK_DUTY,leftLoad=.5f,rightLoad=.5f;
    float dutyLeft=WALK_DUTY_LEFT,dutyRight=WALK_DUTY_RIGHT;
    boolean left=true,right=true,air;

    static float cycleLength(float run,float amplitude,float reach){
        return (WALK_LENGTH+(RUN_LENGTH-WALK_LENGTH)*run)*Math.max(.18f,amplitude)*reach;
    }

    static float reachScale(float speed,float run){
        float walk=smooth((speed-WALK_SPEED)/(1.75f-WALK_SPEED));
        float sprint=smooth((speed-RUN_SPEED)/(5.1f-RUN_SPEED));
        return 1+.10f*(walk+(sprint-walk)*run);
    }

    /** Current shoe contacts and force, before applying this interval's impulse. */
    void prepare(float phase,float speed,float amplitude,float run,boolean terrain,boolean fallen){
        dutyLeft=WALK_DUTY_LEFT+(RUN_DUTY-WALK_DUTY_LEFT)*run;
        dutyRight=WALK_DUTY_RIGHT+(RUN_DUTY-WALK_DUTY_RIGHT)*run;
        duty=(dutyLeft+dutyRight)*.5f;
        if(!terrain){left=right=false;air=true;normalForce=leftLoad=rightLoad=0;return;}
        boolean moving=!fallen&&speed>.12f&&amplitude>.03f;
        float leftWeight=1,rightWeight=1,shape=1;
        if(moving){
            float cycle=phase/TWO_PI;cycle-=(float)Math.floor(cycle);
            float other=cycle+.5f;if(other>=1)other-=1;
            left=cycle<dutyLeft;right=other<dutyRight;
            leftWeight=profile(cycle,dutyLeft,run)/(2*dutyLeft);
            rightWeight=profile(other,dutyRight,run)/(2*dutyRight);
            shape=leftWeight+rightWeight;
            // Small shuffling steps retain static support while their leg
            // excursion fades in; full running has no force during flight.
            if(left||right)shape=1+(shape-1)*amplitude;
        }else if(air&&(offset>-.005f||velocity>0)){
            // Releasing the stick, or hitting a wall, cannot suspend a body in
            // a frozen aerial animation phase. It falls into a quiet two-foot
            // stance without advancing a blocked character's cycle.
            left=right=false;leftWeight=rightWeight=0;
        }else left=right=true;
        air=!left&&!right;
        if(air){normalForce=leftLoad=rightLoad=0;return;}
        // The stance legs extend/compress about their neutral length. Feedback
        // dissipates drift and landing energy, with no tensile ground force.
        float correction=(-LEG_STIFFNESS*offset-LEG_DAMPING*velocity)/GRAVITY;
        normalForce=Math.max(0,Math.min(MAX_NORMAL,shape+correction));
        float weights=leftWeight+rightWeight;
        float share=weights>.0001f?leftWeight/weights:(left?1:0);
        leftLoad=normalForce*share;rightLoad=normalForce-leftLoad;
    }

    void advance(float phase,float speed,float amplitude,float run,boolean terrain,boolean fallen,float dt){
        prepare(phase,speed,amplitude,run,terrain,fallen);
        if(!terrain)return;
        float acceleration=(normalForce-1)*GRAVITY;
        offset+=velocity*dt+.5f*acceleration*dt*dt;
        velocity+=acceleration*dt;
    }

    /** Transfer the COM state into the ordinary jump/ledge ballistic body. */
    void suspend(){
        offset=velocity=normalForce=leftLoad=rightLoad=0;
        left=right=false;air=true;
    }

    private static float profile(float cycle,float duty,float run){
        if(cycle>=duty)return 0;
        float t=cycle/duty;
        float sine=(float)Math.sin(Math.PI*t)*(float)Math.PI*.5f;
        // Broad running pressure with finite contact/off ramps avoids turning a
        // short contact into an exaggerated impulse and an artificial bounce.
        float plateau=Math.min(1,Math.min(t/.12f,(1-t)/.12f))/.88f;
        return sine+(plateau-sine)*(.55f*run);
    }

    private static float smooth(float t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
}
