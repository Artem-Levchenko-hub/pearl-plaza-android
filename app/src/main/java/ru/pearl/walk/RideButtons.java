package ru.pearl.walk;

/** Tracks the owning pointer for each held transport button. */
final class RideButtons {
    enum Button { DRIVE, BRAKE, BACK }

    private final int[] pointer={-1,-1,-1};
    private int generation;

    boolean sync(int currentGeneration){
        if(generation==currentGeneration)return false;
        generation=currentGeneration;
        clear();
        return true;
    }

    int generation(){return generation;}

    boolean held(Button button){return pointer[button.ordinal()]>=0;}

    void press(Button button,int id){
        if(!held(button))pointer[button.ordinal()]=id;
    }

    boolean release(int id){
        for(int i=0;i<pointer.length;i++)if(pointer[i]>=0&&pointer[i]==id){
            pointer[i]=-1;
            return true;
        }
        return false;
    }

    void clear(){java.util.Arrays.fill(pointer,-1);}
}
