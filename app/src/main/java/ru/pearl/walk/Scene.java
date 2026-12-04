package ru.pearl.walk;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.*;
import android.util.Log;
import java.io.InputStream;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static android.opengl.GLES20.*;

final class Scene implements GLSurfaceView.Renderer {
    static final String ASK_SERYOGA="Спросить Серёгу";
    final Context context;
    final World world;
    Runner runner;
    final RideSystem rides;
    final WaterSystem water;
    final CourierTerritories couriers;
    final BirthdayScenario birthday;
    final VladCrowd vladCrowd;
    volatile LiveCutscene liveCutscene;
    final SeryogaStaging seryogaStaging = new SeryogaStaging();
    private final float[] seryogaPose = new float[4];
    private LiveCutscene directedCutscene;
    private boolean vladDialoguePending,vladMountPending;
    private GrishaHall hall;
    private Runner hallReturn;
    private BirthdayStageData hallSet;
    private final HallMoves hallMoves=new HallMoves();
    private final HallPulseRenderer hallPulse=new HallPulseRenderer();
    volatile String hallMoveLabel;
    private final ChaseCamera hallCamera=new ChaseCamera();
    private final ChaseCamera.Solid hallWalls=(x,z,r,y)->hall.blocks(x,z,r,y);
    private final ChaseCamera.Floor hallFloor=(x,z)->hall.world.floor(x,z);
    volatile int hallRemaining=-1;
    volatile boolean hallFighting,hallGrabbed;
    volatile String hallDoorObjective,hallDoorCaption;
    volatile GrishaHall.DoorTarget hallDoorTarget;
    volatile int hallDoorCue;
    volatile float hallDoorAudioLevel;
    private float hallKnockViewBlend;
    private BirthdayStageData stageData;
    private BirthdayStageProps stageProps;
    private boolean stagePropsLoaded;
    private final float[] stageProjection=new float[16],travelProjection=new float[16];
    final DayCycle day=new DayCycle();
    final HeroVitals vitals=new HeroVitals();
    final HeroInventory inventory=new HeroInventory(-47.7f,0f,445.1f);
    final NpcKeyStore npcKeys;
    final NpcEncounters encounters;
    final ClinicConversation clinic;
    final PoliceWindow policeWindow=new PoliceWindow();
    private final PolicePartyWindowRenderer partyWindowRenderer=new PolicePartyWindowRenderer();
    private final FoodCourtWindowRenderer foodCourtRenderer=new FoodCourtWindowRenderer();
    private final WebRopeRenderer webRenderer=new WebRopeRenderer();
    private final HaystackRenderer haystackRenderer=new HaystackRenderer();
    private final RoofHayDetailsRenderer roofDetailsRenderer=new RoofHayDetailsRenderer();
    private final RoofHaySite roofHay;
    private final NpcOutings outings;
    private final NpcOutingPose outingPose;
    private final GrishaMotorcycles motorcycles;
    private final GrishaMotorcycleRenderer motorcycleRenderer=new GrishaMotorcycleRenderer();
    private final float[] motorSound=new float[3];
    private float motorElapsed;
    volatile float motorVolumeLeft,motorVolumeRight,motorPitch=1f;
    private final WebSwing web;
    private boolean webHeld,lastWebHeld;
    private float webCameraBlend,webGripBlend,webGripX,webGripY,webGripZ;
    private final float[] webRestPalms=new float[6];
    private float webNoticeTime,markWebAssist,hayEffectAge=-1f;
    volatile boolean webAvailable,webNotice;
    static final String WEB_UNLOCK="Новый вид перемещения — паутина";
    final EasterEggProgress easterEggs=new EasterEggProgress();
    private final SchoolElephant elephant;
    private final ChalkCircle chalkCircle;
    private final ChalkCircleRenderer chalkRenderer=new ChalkCircleRenderer();
    private final CanalFisherman fisherman=new CanalFisherman();
    private final CanalFishermanRenderer fishermanRenderer=new CanalFishermanRenderer();
    private final SchoolElephantRenderer elephantRenderer=new SchoolElephantRenderer();
    volatile BoatDialogue.Line boatSpeech;
    volatile float boatSpeechOffset;
    private final float[] lighting=new float[4];
    private final float[] combatPose=new float[32];
    private final SwimPose swimPose=new SwimPose();
    private final RideRenderer rideRenderer=new RideRenderer();
    final ImpactEffects impacts=new ImpactEffects();
    private final ImpactRenderer impactRenderer=new ImpactRenderer(impacts.pieces.length);
    private final ChaseCamera camera=new ChaseCamera();
    private final ChaseCamera directedCamera=new ChaseCamera();
    private final float[] shotPosition=new float[6];
    private final ChaseCamera.Solid cameraObstacles=this::cameraSolid;
    private final ChaseCamera.Floor cameraSupport=this::cameraFloor;
    private final HeroItemRenderer itemRenderer=new HeroItemRenderer();
    private final BladeTrailRenderer bladeTrailRenderer=new BladeTrailRenderer();
    private final NpcRenderer npcRenderer=new NpcRenderer();
    private final BirthdaySiteRenderer birthdayProps=new BirthdaySiteRenderer();
    private final HatShop hatShop=new HatShop();
    private boolean waitForClinicPreviewStep;
    private final HatShopRenderer hatShopRenderer=new HatShopRenderer();
    private final MarkNoteProp markNote=new MarkNoteProp();
    private final TerritoryRenderer territoryRenderer=new TerritoryRenderer();
    private final HeroCombat combat=new HeroCombat();
    private final HeroMelee melee=new HeroMelee();
    private final NpcSystem npcs;
    private final NpcMobility mobility;
    NpcSystem.GuideView npcGuidance(){
        NpcSystem.GuideView shared=outings.guidance();
        return shared==null?npcs.guidance():shared;
    }
    private final HeroCombat.FantasyContact fantasyContact;
    private final HeroCombat.BladeOcclusion bladeOcclusion;
    private final HeroMelee.Contact streetMelee;
    private final NpcSystem.HeroDamage rivalDamage=this::hitFromRival;
    private WaterRenderer waterRenderer;
    volatile RideSystem.Kind riding,nearRide;
    volatile int rideKph;
    volatile String rideNotice;
    volatile String actionLabel,territoryStatus;
    volatile float paintProgress;
    volatile boolean inWater,paddling,attackAvailable,markRiding,npcPassenger;
    volatile float markGoalX=Float.NaN,markGoalZ=Float.NaN;
    volatile float swimStamina=1f;
    private boolean interactHeld,guardHeld,guardedAttackQueued,combatCancelRequested;
    private int interactionPresses,attackPresses;
    private final DesktopInput desktopInput=new DesktopInput();
    volatile int rideInputGeneration;
    private boolean respawnRequested,paintAction;
    private String voicePhrase;
    private int voicePhraseListener=-1;
    private boolean playerSpeaking;
    private long voiceFloorRequested,voiceFloorApplied;
    volatile boolean voiceDetectionEnabled,voiceNearby;
    volatile String voiceListener;
    volatile int voiceListenerId=-1,heldVoiceListener=-1;
    private volatile boolean territoryMode=true;
    private float lookHold,noticeTime;
    final DistrictMap map;
    final GameAudio audio;
    private final ImpactAudio impactAudio;
    final GaitPose skeleton;
    private final FenceClimbPose fencePose=new FenceClimbPose();
    private final FenceClimb.Obstruction climbObstruction;
    final float[] proj=new float[16],view=new float[16],vp=new float[16],planes=new float[24];
    private int skyBuffer,skyArray;
    private boolean vertexArrays;
    private Mesh[] city,hero,heroShadow,grass,seryogaPocket;
    private MeshGroup[] cityGroups;
    private int bodyTexture,shadowMap,shadowTarget,skeletonLocation;
    volatile int width,height,depthBits,samples,textureLimit;
    volatile String gpuName="—",glVersion="—";
    private static final int SHADOW_SIZE=256;
    private float anisotropy=1;
    private int streetsProgram,streetsVP,streetsEye,streetsActor,streetsTime;
    private int streetsDay,actorDay,skyDay,actorWetness,waterPoseLocation,actorInteriorLight;
    private int skyLens,stageCutOrigin,stageCutSize,storyScale;
    private int streetsDentContact,streetsDentSurface;
    private boolean hadVisibleDents;
    private int actorCoverageUniform,bikeRigUniform,fenceHandsUniform;
    private float interiorLight;
    int program,sky,p,uv,col,matrix,actor,gait,pose,balance,soles,shadow,eye,skyPos,skyAim;
    float yaw,pitch=.035f,lookX,lookY,stickX,stickY,cameraY=1.05f;
    volatile float desiredDistance=3.85f;
    boolean jumpRequested;
    private boolean climbOnlyJump;
    volatile boolean ready;
    volatile boolean softwareGpu;
    volatile float hudX,hudZ,hudYaw;
    volatile float hudHeading;
    private float leadX,leadZ,turnWeight,driveWeight;
    private final float[] dryBirthdayCheckpoint;
    volatile boolean atEdge;
    private long previous,requestedFrame;
    private int requestedFps=60;
    volatile int frames;
    Scene(Context c,World w)throws Exception {
        context=c;world=w;runner=new Runner(w);rides=new RideSystem(w,CourierTerritories.parking(w));yaw=w.spawnYaw;
        roofHay=new RoofHaySite(w);
        web=new WebSwing(c,w);
        motorcycles=new GrishaMotorcycles(w);
        water=new WaterSystem(w,w.waterData,rides::overlapsVehicles);
        rides.setResidentWater(water);
        dryBirthdayCheckpoint=water.snapshot();
        climbObstruction=(x,z,radius)->rides.overlapsParked(x,z,radius)||water.blocksFenceClimb(x,z,radius);
        NpcSystem.Environment npcGround=new NpcSystem.Environment(){
            private final World.Contact bodyContact=new World.Contact();
            @Override public float floor(float x,float z){return world.floorNear(x,z,0f);}
            @Override public boolean canOccupy(float x,float z,float radius,float y){
                return world.walkable(x,z,y)&&!world.solidAt(x,z,radius,y+.4f)&&
                        !water.blocksFenceClimb(x,z,radius)&&!rides.overlapsParked(x,z,radius);
            }
            @Override public float bodyFloor(float x,float z,float maxY,float radius){
                return world.floorBelow(x,z,maxY,radius);
            }
            @Override public boolean bodyClear(float x,float y,float z,float radius){
                return bodyClear(x,y,z,radius,null);
            }
            @Override public boolean bodyClear(float x,float y,float z,float radius,RideSystem.Vehicle exempt){
                return World.inside(world.boundary,x,z)&&
                        !world.contactHeight(x,z,radius,y-radius+.026f,y-radius,y+radius,bodyContact)&&
                        !rides.vehicleSolidAt(x,z,radius,y,exempt)&&
                        (!water.blocksFenceClimb(x,z,radius)||world.floorBelow(x,z,y+radius,radius)>water.level()+.25f);
            }
            @Override public boolean lineClear(float x,float y,float z,float tx,float ty,float tz){
                return npcLineClear(x,y,z,tx,ty,tz);
            }
        };
        npcs=new NpcSystem(npcGround,rides);
        motorcycles.connectTraffic(rides,npcs);
        mobility=new NpcMobility(w,rides,water,npcs,new NpcDriveNavigation(w,water,c));
        npcs.setMobility(mobility);
        rides.pedestrianContacts=npcs::drivenCarSweep;
        audio=new GameAudio(c);impactAudio=new ImpactAudio(audio::impact);
        rides.impactListener=new RideSystem.ImpactListener(){
            @Override public void moved(RideSystem.Vehicle ride,float fromX,float fromY,float fromZ,
                                        float fromHeading,float dt){
                if(ride.kind!=RideSystem.Kind.CAR||rides.droppingIntoWater()||ride!=rides.active&&!rides.residentDriving(ride)){
                    npcs.vehicleSweep(fromX,fromY,fromZ,fromHeading,ride.x,ride.y,ride.z,ride.heading,
                            ride.model.width*.5f,ride.model.length*.5f,dt);
                }
                impacts.disturbPieces(ride,fromX,fromY,fromZ,dt);
            }
            @Override public void collided(RideSystem.Vehicle ride,RideSystem.Vehicle other,World.Solid solid,
                                           float x,float y,float z,float nx,float nz,float closingSpeed){
                ImpactEffects.Surface surface=impacts.contact(solid,other!=null,x,y,z,nx,nz,closingSpeed,
                        ride==rides.active||other!=null&&other==rides.active);
                impactAudio.offer(surface,x,y,z,closingSpeed);
                impacts.crumple(ride,x,y,z,nx,nz,closingSpeed);
                if(other!=null)impacts.crumple(other,x,y,z,-nx,-nz,closingSpeed);
            }
        };
        try(InputStream in=c.getAssets().open("pedestrian-routes.bin")){npcs.loadStreetRoutes(in);}
        birthday=new BirthdayScenario(npcs);
        vladCrowd=new VladCrowd(npcs);
        if(w.interiorAt(inventory.pickupX,inventory.pickupZ))npcs.enablePlazaCrowd();
        bladeOcclusion=(x,z,radius,y)->{
            if(rides.vehicleSolidAt(x,z,radius,y))return true;
            if(!w.solidAt(x,z,radius,y))return false;
            if(!breakFoodCourtPane(w.foodCourtGlass.bladeContact(x,y,z,radius)))return true;
            audio.bladeContact();
            return w.solidAt(x,z,radius,y);
        };
        fantasyContact=(hx,hy,hz,rx,ry,rz,radius)->{
            int id=npcs.findRingContact(hx,hy,hz,rx,ry,rz,radius);
            return id>=0&&npcs.applyContact(id,hx,hz);
        };
        combat.setEnabled(true);
        streetMelee=this::streetPunch;
        couriers=new CourierTerritories(w,npcs,rides,npcGround);
        npcKeys=new NpcKeyStore(c);
        SharedPreferences npcNotes=c.getSharedPreferences("npc_memory",Context.MODE_PRIVATE);
        NpcMemory memory=new NpcMemory(name->npcNotes.getString(name,""),
                (name,value)->npcNotes.edit().putString(name,value).apply());
        encounters=new NpcEncounters(npcs,new NpcDialogue(npcKeys),this::npcLineClear,
                easterEggs,memory,()->NpcAgent.Story.fromBirthday(birthday.stage(),territoryMode),birthday::stage,
                NpcPlaces.read(World.text(c,"npc-places.json")));
        clinic=new ClinicConversation(npcs);
        elephant=new SchoolElephant(world);
        outings=new NpcOutings(w,npcs,mobility,water,elephant,policeWindow);
        encounters.setOutings(outings);
        outingPose=new NpcOutingPose(NpcDailyClips.read(c.getAssets().open(NpcDailyClips.ASSET)));
        chalkCircle=new ChalkCircle(world);
        map=new DistrictMap(c);
        try(InputStream in=c.getAssets().open("gait.bin")){skeleton=new GaitPose(in);}
    }
    private boolean npcLineClear(float x,float y,float z,float tx,float ty,float tz){
        int samples=Math.max(1,(int)Math.ceil(Math.hypot(tx-x,tz-z)/.15f));
        for(int i=1;i<=samples;i++){
            float a=(float)i/samples;
            float px=x+(tx-x)*a,pz=z+(tz-z)*a,py=y+(ty-y)*a;
            if(world.solidAt(px,pz,.08f,py)||rides.vehicleSolidAt(px,pz,.08f,py))return false;
        }
        return true;
    }
    String ambientStoryCaption(){
        if(liveCutscene!=null||insideGrishaHall())return null;
        BoatDialogue.Line line=boatSpeech;
        if(line!=null)return line.speaker+": "+line.text;
        String clinicLine=clinic.caption();
        if(clinicLine!=null)return clinicLine;
        return elephant.caption();
    }
    boolean territoryMode(){return territoryMode;}
    void setTerritoryMode(boolean enabled){territoryMode=enabled;}
    synchronized void stick(int generation,float x,float y){
        if(generation!=rideInputGeneration)return;
        stickX=x;stickY=y;
    }
    synchronized void look(float x,float y){lookX+=x;lookY+=y;}
    synchronized boolean desktopKeyDown(int keyCode,int repeatCount){
        int button=DesktopInput.button(keyCode);
        if(button==0)return false;
        if(desktopInput.press(button,repeatCount)&&button==DesktopInput.INTERACT){
            if(vitals.alive())requestInteraction();
            else respawnRequested=true;
        }
        return true;
    }
    synchronized boolean desktopKeyUp(int keyCode){
        int button=DesktopInput.button(keyCode);
        if(button==0)return false;
        desktopInput.release(button);
        return true;
    }
    void zoom(float ratio){
        if(ratio>.3f&&ratio<3)desiredDistance=Math.max(.88f,Math.min(5.65f,desiredDistance/ratio));
    }
    synchronized void jump(){jumpRequested=true;climbOnlyJump=false;}
    synchronized void holdWeb(boolean held){webHeld=held;}
    int traversalProgress(){return world.foodCourtGlass.snapshot();}
    void restoreTraversalProgress(int mask){
        world.foodCourtGlass.restore(mask);
        web.release();
        markWebAssist=webNoticeTime=0f;webNotice=webAvailable=false;
    }
    synchronized void climbOnSpaceRelease(){
        if(!jumpRequested){jumpRequested=true;climbOnlyJump=true;}
    }
    private void requestInteraction(){interactionPresses=Math.min(3,interactionPresses+1);}
    synchronized void interact(){requestInteraction();interactHeld=true;}
    String pollEasterCutscene(){
        String clip=chalkCircle.poll();
        if(clip==null)clip=hatShop.poll();
        return clip!=null?clip:fisherman.poll();
    }
    void completeEasterCutscene(EasterEggProgress.Egg egg){
        if(egg==EasterEggProgress.Egg.CHALK_CIRCLE)chalkCircle.finishCutscene();
        easterEggs.complete(egg);
    }
    private void clearEasterEncounters(){
        hatShop.clear();
        fisherman.clear();
        chalkCircle.reset();
        clinic.resetVisit();
        policeWindow.reset();
        elephant.cancelReply();
        waitForClinicPreviewStep=false;
    }
    synchronized void knockHallDoor(){if(insideGrishaHall())requestInteraction();}
    synchronized void endInteraction(){interactHeld=false;}
    synchronized void attack(){
        attackPresses=Math.min(2,attackPresses+1);
        guardedAttackQueued|=guardHeld||desktopInput.guarding();
    }
    synchronized void guard(boolean held){guardHeld=held;}
    synchronized void requestRespawn(){respawnRequested=true;}
    synchronized void playerVoiceSpeaking(boolean speaking){
        if(speaking&&!playerSpeaking)voiceFloorRequested++;
        playerSpeaking=speaking;
    }
    synchronized boolean voiceFloorPending(){return voiceFloorRequested!=voiceFloorApplied;}
    synchronized void queueVoicePhrase(String phrase){queueVoicePhrase(phrase,-1);}
    synchronized void queueVoicePhrase(String phrase,int listener){
        if(voiceNearby||listener>=0){
            voiceFloorRequested++;
            voicePhrase=phrase;
            voicePhraseListener=listener;
        }
    }
    synchronized void clearVoicePhrase(){voicePhrase=null;}
    private synchronized void changeRide(RideSystem.Vehicle vehicle){
        stickX=stickY=0;
        riding=vehicle==null?null:vehicle.kind;
        rideInputGeneration++;
    }
    synchronized void presentAt(long timestamp,int fps){requestedFrame=timestamp;requestedFps=fps;}
    synchronized void release(){
        desktopInput.reset();
        webHeld=false;
        stickX=stickY=lookX=lookY=0;
        jumpRequested=climbOnlyJump=interactHeld=guardHeld=false;
        interactionPresses=attackPresses=0;
        guardedAttackQueued=false;
        combatCancelRequested=true;
        voicePhrase=null;
        playerSpeaking=false;
        previous=requestedFrame=0;
    }
    int shader(int kind,String source){
        int s=glCreateShader(kind);glShaderSource(s,source);glCompileShader(s);
        int[] ok=new int[1];glGetShaderiv(s,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(s));
        return s;
    }
    int link(String vs,String fs){
        int v=shader(GL_VERTEX_SHADER,vs),f=shader(GL_FRAGMENT_SHADER,fs),id=glCreateProgram();
        glAttachShader(id,v);glAttachShader(id,f);
        glBindAttribLocation(id,0,"aPos");glBindAttribLocation(id,1,"aUv");glBindAttribLocation(id,2,"aColor");
        glLinkProgram(id);
        int[] ok=new int[1];glGetProgramiv(id,GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(id));
        glDeleteShader(v);glDeleteShader(f);
        return id;
    }
    int texture(String name,int unit,boolean repeat)throws Exception{
        int[] id=new int[1];glGenTextures(1,id,0);glActiveTexture(GL_TEXTURE0+unit);glBindTexture(GL_TEXTURE_2D,id[0]);
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inScaled=false;opts.inPremultiplied=name.equals("foliage.png");
        if(textureLimit<4096){
            opts.inJustDecodeBounds=true;
            try(InputStream in=context.getAssets().open(name)){BitmapFactory.decodeStream(in,null,opts);}
            opts.inJustDecodeBounds=false;
            opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>textureLimit)opts.inSampleSize*=2;
        }
        Bitmap bmp;
        try(InputStream in=context.getAssets().open(name)){bmp=BitmapFactory.decodeStream(in,null,opts);}
        if(bmp==null)throw new IllegalStateException(name);
        boolean pot=(bmp.getWidth()&(bmp.getWidth()-1))==0&&(bmp.getHeight()&(bmp.getHeight()-1))==0;
        GLUtils.texImage2D(GL_TEXTURE_2D,0,bmp,0);bmp.recycle();
        if(pot)glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,pot?GL_LINEAR_MIPMAP_LINEAR:GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        if(anisotropy>1 && (unit==0||unit==5||unit==6))glTexParameterf(GL_TEXTURE_2D,0x84FE,anisotropy);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,repeat?GL_REPEAT:GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        return id[0];
    }
    private void createShadowTarget(){
        int[] id=new int[1];
        glActiveTexture(GL_TEXTURE2);
        glGenTextures(1,id,0);shadowMap=id[0];
        glBindTexture(GL_TEXTURE_2D,shadowMap);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,SHADOW_SIZE,SHADOW_SIZE,0,GL_RGBA,GL_UNSIGNED_BYTE,null);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glGenFramebuffers(1,id,0);shadowTarget=id[0];
        glBindFramebuffer(GL_FRAMEBUFFER,shadowTarget);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,shadowMap,0);
        glGenRenderbuffers(1,id,0);
        glBindRenderbuffer(GL_RENDERBUFFER,id[0]);
        glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT16,SHADOW_SIZE,SHADOW_SIZE);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,id[0]);
        if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Character shadow framebuffer incomplete");
        glBindFramebuffer(GL_FRAMEBUFFER,0);glBindRenderbuffer(GL_RENDERBUFFER,0);
        glBindTexture(GL_TEXTURE_2D,bodyTexture);
    }
    private void createVertexArrays(){
        if(vertexArrays){
            for(Mesh[] group:new Mesh[][]{city,hero,heroShadow,grass,seryogaPocket})
                for(Mesh mesh:group)mesh.prepareVertexArray(p,uv,col);
        }
        FloatBuffer vertices=ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(new float[]{-1,-1,3,-1,-1,3}).position(0);
        // ES3 disallows the client-array sky used by the original ES2 renderer.
        int[] id=new int[1];glGenBuffers(1,id,0);skyBuffer=id[0];
        glBindBuffer(GL_ARRAY_BUFFER,skyBuffer);glBufferData(GL_ARRAY_BUFFER,24,vertices,GL_STATIC_DRAW);
        if(vertexArrays){
            GLES30.glGenVertexArrays(1,id,0);skyArray=id[0];GLES30.glBindVertexArray(skyArray);
            glEnableVertexAttribArray(skyPos);glVertexAttribPointer(skyPos,2,GL_FLOAT,false,8,0);
            GLES30.glBindVertexArray(0);
        }
        glBindBuffer(GL_ARRAY_BUFFER,0);
    }
    @Override public void onSurfaceCreated(GL10 unused,EGLConfig config){
        ready=false;
        try{
            glVersion=glGetString(GL_VERSION);
            gpuName=glGetString(GL_RENDERER);
            vertexArrays=glVersion.startsWith("OpenGL ES 3.");
            softwareGpu=RenderProfile.isSoftwareRenderer(gpuName);
            int[] limit=new int[1];glGetIntegerv(GL_MAX_TEXTURE_SIZE,limit,0);
            textureLimit=Math.max(64,limit[0]);
            glGetIntegerv(GL_DEPTH_BITS,limit,0);depthBits=limit[0];
            glGetIntegerv(GL_SAMPLES,limit,0);samples=limit[0];
            if(glGetString(GL_EXTENSIONS).contains("GL_EXT_texture_filter_anisotropic")){
                float[] max=new float[1];glGetFloatv(0x84FF,max,0);anisotropy=Math.min(4,max[0]);
            }else anisotropy=1;
            String vertex=World.text(context,"world.vert");
            String fragment=World.text(context,"world.frag").replace("// @food-court-cut",world.foodCourtGlass.shaderCut());
            program=link(vertex,"#define ACTOR_PASS\n"+fragment);
            String environment="#define ENVIRONMENT_PASS\n";
            String dents="#define IMPACT_DEFORMATION\n";
            try{
                streetsProgram=link(environment+dents+vertex,environment+dents+fragment);
            }catch(IllegalStateException unsupported){
                Log.w("PearlWalk","Surface deformation shader unavailable",unsupported);
                streetsProgram=link(environment+vertex,environment+fragment);
            }
            streetsDentContact=glGetUniformLocation(streetsProgram,"uDentContact[0]");
            streetsDentSurface=glGetUniformLocation(streetsProgram,"uDentSurface[0]");
            hadVisibleDents=false;
            stageCutOrigin=glGetUniformLocation(streetsProgram,"uStageCutOrigin");
            stageCutSize=glGetUniformLocation(streetsProgram,"uStageCutSize");
            streetsVP=glGetUniformLocation(streetsProgram,"uVP");streetsEye=glGetUniformLocation(streetsProgram,"uEye");
            streetsActor=glGetUniformLocation(streetsProgram,"uActor");streetsTime=glGetUniformLocation(streetsProgram,"uTime");
            streetsDay=glGetUniformLocation(streetsProgram,"uDayCycle");
            actorDay=glGetUniformLocation(program,"uDayCycle");actorWetness=glGetUniformLocation(program,"uWetness");
            waterPoseLocation=glGetUniformLocation(program,"uWaterPose");
            actorInteriorLight=glGetUniformLocation(program,"uInteriorLight");
            actorCoverageUniform=glGetUniformLocation(program,"uActorCoverage");
            bikeRigUniform=glGetUniformLocation(program,"uBikeRig");
            sky=link("attribute vec2 a;varying mediump vec2 pos;void main(){pos=a;gl_Position=vec4(a,1.,1.);}",World.text(context,"sky.frag"));
            skyPos=glGetAttribLocation(sky,"a");skyAim=glGetUniformLocation(sky,"aim");skyDay=glGetUniformLocation(sky,"uDayCycle");
            skyLens=glGetUniformLocation(sky,"uLens");
            glUseProgram(sky);glUniform1i(glGetUniformLocation(sky,"clouds"),4);
            glUseProgram(program);
            storyScale=glGetUniformLocation(program,"uStoryScale");
            glUniform2f(storyScale,1f,1f);
            p=glGetAttribLocation(program,"aPos");uv=glGetAttribLocation(program,"aUv");col=glGetAttribLocation(program,"aColor");
            matrix=glGetUniformLocation(program,"uVP");actor=glGetUniformLocation(program,"uActor");
            gait=glGetUniformLocation(program,"uGait");pose=glGetUniformLocation(program,"uPose");
            balance=glGetUniformLocation(program,"uBalance");
            soles=glGetUniformLocation(program,"uSoles");
            shadow=glGetUniformLocation(program,"uShadow");
            skeletonLocation=glGetUniformLocation(program,"uSkeleton[0]");
            fenceHandsUniform=glGetUniformLocation(program,"uClimbHands[0]");
            eye=glGetUniformLocation(program,"uEye");
            String[] uniforms={"uGround","uSign","uFace","uCladding","uDaylight","uElevation","uGrain","uFoliage"};
            String[] textures={"ground.webp","sign.png","human.jpg","cladding.jpg","daylight.webp","south-facade.jpg","surfaces.webp","foliage.png"};
            int groundTexture=0,signTexture=0;
            for(int i=0;i<textures.length;i++){
                int handle=texture(textures[i],i,i==3||i==4);
                if(i==0)groundTexture=handle;
                if(i==1)signTexture=handle;
                if(i==2)bodyTexture=handle;
            }
            glUniform1i(glGetUniformLocation(program,"uFace"),2);
            glUniform1i(glGetUniformLocation(program,"uDaylight"),4);
            glUseProgram(streetsProgram);
            for(int i=0;i<uniforms.length;i++)glUniform1i(glGetUniformLocation(streetsProgram,uniforms[i]),i);
            city=Mesh.load(context,"world.bin");hero=Mesh.load(context,"hero.bin");
            heroShadow=Mesh.load(context,"hero-lod.bin");
            seryogaPocket=Mesh.load(context,"seryoga-pocket.pmesh");
            grass=Mesh.load(context,"grass.bin");
            MeshVisibility.load(context,city);
            Mesh.bindBreakables(city,world);
            cityGroups=MeshGroup.build(city);
            createVertexArrays();
            rideRenderer.load(this,vertexArrays);
            impactRenderer.load(this,vertexArrays);
            npcRenderer.load(this,vertexArrays,bodyTexture);
            birthdayProps.load(this,vertexArrays);
            hatShopRenderer.load(vertexArrays,this::link);
            elephantRenderer.load(this,vertexArrays);
            partyWindowRenderer.load(this,vertexArrays);
            foodCourtRenderer.load(this,vertexArrays);
            webRenderer.load(this,vertexArrays);
            haystackRenderer.load(this,vertexArrays);
            roofDetailsRenderer.load(this,vertexArrays);
            motorcycleRenderer.load(this,vertexArrays);
            chalkRenderer.load(this,vertexArrays);
            stageProps=new BirthdayStageProps();
            stagePropsLoaded=false;
            stageData=null;
            directedCutscene=null;
            itemRenderer.load(vertexArrays,this::link);
            markNote.load(vertexArrays,this::link);
            bladeTrailRenderer.load(vertexArrays,this::link);
            hallPulse.load(this::link);
            territoryRenderer.load(this,vertexArrays,groundTexture,signTexture);
            if(water.boardCount()>0)waterRenderer=new WaterRenderer(context,world.waterData);
            createShadowTarget();
            glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);glClearColor(.77f,.82f,.85f,1);
            int error=glGetError();
            if(error!=GL_NO_ERROR)throw new IllegalStateException("GL initialization "+error);
            synchronized(this){previous=0;}
            ready=true;
            Log.i("PearlWalk","scene ready, batches="+city.length+", VAO="+vertexArrays);
        }catch(Exception e){throw new RuntimeException("Scene load",e);}
    }
    float aspect=1;
    @Override public void onSurfaceChanged(GL10 unused,int width,int height){
        glViewport(0,0,width,height);aspect=(float)width/Math.max(height,1);
        this.width=width;this.height=height;
        Matrix.perspectiveM(proj,0,56,aspect,.075f,350);
    }
    void frustum(){
        for(int axis=0;axis<3;axis++)for(int side=0;side<2;side++){
            int at=(axis*2+side)*4,sign=side==0?1:-1;
            for(int k=0;k<4;k++)planes[at+k]=vp[k*4+3]+sign*vp[k*4+axis];
        }
    }
    synchronized void resetPresentationTime(){previous=0;}

    @Override public void onDrawFrame(GL10 gl){
        long now;float dt,elapsed,cutsceneElapsed;
        int attacks,interactions;
        float sx,sy;boolean pressedJump,climbOnly,interact,holdAction,guard,guardedAttack,cancelCombat,brake,respawn;
        String utterance;int utteranceListener;
        boolean holdWeb,voiceBegan,voiceInProgress;
        long floorRequest;
        synchronized(this){
            // Coalesced GL draws consume the latest display timestamp once.
            // A late driver wakeup should not change the length of a stride.
            now=requestedFrame;
            cutsceneElapsed=FrameClock.presentationSeconds(previous,now);
            elapsed=FrameClock.simulationSeconds(previous,now);previous=now;
            dt=FrameClock.movementSeconds(elapsed,requestedFps);
            yaw+=lookX;pitch=Math.min(1.08f,Math.max(-.36f,pitch+lookY));
            if(lookX!=0||lookY!=0)lookHold=1.4f;
            lookX=lookY=0;sx=stickX;sy=stickY;
            boolean driving=riding!=null;
            if(desktopInput.moving()){
                sx=desktopInput.lateral(driving||markRiding);sy=desktopInput.forward(driving||markRiding);
            }
            pressedJump=jumpRequested;climbOnly=climbOnlyJump;
            jumpRequested=climbOnlyJump=false;
            interactions=interactionPresses;interactionPresses=0;
            interact=interactions>0;
            holdAction=interactHeld||desktopInput.interacting();
            attacks=attackPresses;attackPresses=0;
            guardedAttack=guardedAttackQueued;guardedAttackQueued=false;
            guard=guardHeld||desktopInput.guarding();
            holdWeb=webHeld||desktopInput.webHeld();
            brake=driving&&desktopInput.braking();
            cancelCombat=combatCancelRequested;combatCancelRequested=false;
            respawn=respawnRequested;respawnRequested=false;
            utterance=voicePhrase;voicePhrase=null;utteranceListener=voicePhraseListener;voicePhraseListener=-1;
            floorRequest=voiceFloorRequested;voiceBegan=floorRequest!=voiceFloorApplied;
            voiceInProgress=playerSpeaking;
        }
        if(voiceBegan){
            encounters.playerStartedSpeaking();
            synchronized(this){voiceFloorApplied=floorRequest;}
        }
        LiveCutscene timed=liveCutscene;
        if(timed!=null||insideGrishaHall()){
            clinic.hide();
            web.release();webAvailable=false;webNotice=false;
        }
        LiveCutscene live=timed!=null&&!timed.inGameplay()?timed:null;
        boolean pouring=timed!=null&&timed.poursWater();
        if(timed!=directedCutscene){
            stageData=null;
            if(pouring)prepareAuthoredCutscene(timed);
            else if(live!=null){
                if(live.shot.authored)prepareAuthoredCutscene(live);
                else prepareLiveCutscene(live);
            }
            directedCutscene=timed;
            cutsceneElapsed=0f;
        }
        if(timed!=null)timed.advance(cutsceneElapsed);
        if(live!=null){
            if(stageData!=null){
                drawAuthoredCutscene(live,stageData.sample(live.seconds()),now);
                frames++;
                live.frameRendered();
                return;
            }
            sx=0f;
            sy=live.walk();
            pressedJump=climbOnly=interact=holdAction=guard=brake=respawn=false;
            attacks=0;
            utterance=null;
        }
        if(pouring||birthday.stage()==BirthdayScenario.Stage.CANAL_POUR){
            sx=sy=0f;
            pressedJump=climbOnly=interact=holdAction=guard=brake=respawn=false;
            attacks=0;
        }
        if(cancelCombat)cancelFight();
        if(insideGrishaHall()){
            playHallFrame(now,dt,sx,sy,pressedJump,attacks,guard,guardedAttack,interact?interactions:0,respawn,timed);
            return;
        }
        if(!holdAction||interact)paintAction=false;
        vitals.advance(dt);
        world.foodCourtGlass.advance(dt);
        markWebAssist=!holdWeb&&lastWebHeld?0f:Math.max(0f,markWebAssist-dt);
        lastWebHeld=holdWeb;
        webNoticeTime=Math.max(0f,webNoticeTime-dt);
        if(hayEffectAge>=0f&&!roofHay.active())hayEffectAge+=dt;
        day.advance(elapsed);day.sampleLighting(lighting);
        motorElapsed+=elapsed;
        if(Math.abs(runner.x+551f)<145f&&Math.abs(runner.z-290f)<155f){
            motorcycles.advance(motorElapsed,dt,live==null&&vitals.alive()?runner:null);
            motorElapsed=0f;
            motorcycles.sampleAudio(runner.x,runner.z,yaw,motorSound);
            float gain=motorSound[0]*(.72f+.22f*motorSound[2]);
            float pan=motorSound[1];
            motorVolumeLeft=gain*(1f-.63f*Math.max(0f,pan));
            motorVolumeRight=gain*(1f+.63f*Math.min(0f,pan));
        }else motorVolumeLeft=motorVolumeRight=0f;
        boolean scenario=territoryMode;
        float sn=(float)Math.sin(yaw),cs=(float)Math.cos(yaw);
        float dx=sx*cs+sy*sn,dz=sx*sn-sy*cs;
        if(live!=null&&live.shot==LiveCutscene.Shot.OPENING){
            dx=sy*(float)Math.sin(world.spawnYaw);
            dz=-sy*(float)Math.cos(world.spawnYaw);
        }
        if(live!=null&&live.atSeryoga()){
            float ax=BirthdayScenario.ASHTRAY_X-runner.x,az=BirthdayScenario.ASHTRAY_Z-runner.z;
            float distance=(float)Math.hypot(ax,az);
            sy=live.seryogaApproach()*Math.max(0f,Math.min(1f,(distance-.77f)*2.2f));
            dx=distance>0f?ax*sy/distance:0f;
            dz=distance>0f?az*sy/distance:0f;
        }
        boolean knewWeb=world.foodCourtGlass.learned();
        float webIntent=(float)Math.hypot(dx,dz);
        float webAimX=webIntent>.12f?dx/webIntent:sn,webAimZ=webIntent>.12f?dz/webIntent:-cs;
        float priorSpeed=runner.speed;
        int steps=Math.max(1,(int)Math.ceil(dt*120));
        RideSystem.Vehicle vehicle;
        boolean mounted;
        synchronized(rides){
            if(!vitals.alive()){
                pressedJump=interact=brake=false;
                attacks=0;
                sx=sy=dx=dz=0;
                if(respawn){
                    respawnAtStart();
                    sn=(float)Math.sin(yaw);cs=(float)Math.cos(yaw);
                }
            }
            if(interact&&!roofHay.active()&&(!runner.climb.active()||birthday.stage().phoneAction())){
                RideSystem.Vehicle previousRide=rides.active;
                boolean wasPaddling=water.riding(),wasMounted=birthday.mark.riding();
                interactInWorld();
                if(insideGrishaHall()){
                    playHallFrame(now,0f,0f,0f,false,0,false,false,0,false,timed);
                    return;
                }
                if(previousRide!=rides.active||wasPaddling!=water.riding()||wasMounted!=birthday.mark.riding()){
                    changeRide(rides.active);
                    brake=false;
                    sx=sy=dx=dz=0;
                }
            }
            if(outings.ownsPlayerPose()){
                if(Math.hypot(sx,sy)>.35f||pressedJump)outings.stopByPlayer(outings.companion());
                else{
                    sx=sy=dx=dz=0f;
                    attacks=0;
                }
            }
            vehicle=rides.active;
            mounted=birthday.mark.riding();
            boolean canSwing=knewWeb&&timed==null&&canSwingNow();
            web.control(runner,canSwing&&(holdWeb||markWebAssist>0f),webAimX,webAimZ,dt);
            if(mounted&&web.attached())birthday.mark.beginWebCarry(runner);
            if(pressedJump&&!climbOnly&&sn<-.3f&&sideEncounterOnFoot()&&RoofHaySite.LEAP.equals(roofHay.action(runner))){
                beginHayLeap();
            }
            if(roofHay.active()){
                web.release();
                for(int i=0;i<steps;i++)rides.stepUnoccupied(dt/steps);
                roofHay.step(runner,dt);
                if(roofHay.active())hayEffectAge=roofHay.leapAge();
                else{
                    hayEffectAge=roofHay.leap.duration;
                    easterEggs.complete(EasterEggProgress.Egg.ROOF_HAY);
                }
                water.dryOnLand(dt);
                skeleton.update(world,runner,dt);
            }else if(mounted){
                if(pressedJump&&!climbOnly)jumpTowardWindow(dx,dz,sn,-cs);
                float step=dt/steps;
                for(int i=0;i<steps;i++){
                    rides.stepUnoccupied(step);
                    float fromX=runner.x,fromY=runner.y,fromZ=runner.z,fromHeading=runner.heading;
                    stepWithMark(dx,dz,sx,sy,step);
                    runner.recordMountedCrossing(fromX,fromY,fromZ);
                    if(!birthday.mark.riding())break;
                    if(live==null&&vitals.alive()&&!birthday.mark.carryingOnWeb())npcs.markSweep(fromX,fromY,fromZ,fromHeading,
                            runner.x,runner.y,runner.z,runner.heading,step,impacts);
                    water.dryOnLand(step);
                }
            }else if(vehicle!=null){
                float step=dt/steps;
                for(int i=0;i<steps;i++){
                    if(rides.active!=null)rides.step(runner,sx,sy,brake,step,water);
                    else{
                        rides.stepUnoccupied(step);
                        if(water.ownsRunner())water.step(runner,dx,dz,step);
                    }
                    if(!water.ownsRunner())water.dryOnLand(step);
                }
                if(vehicle!=rides.active){
                    changeRide(rides.active);
                    skeleton.afterRide();
                    vehicle=rides.active;
                }
            }else if(pouring||birthday.stage()==BirthdayScenario.Stage.CANAL_POUR){
                for(int i=0;i<steps;i++)rides.stepUnoccupied(dt/steps);
                water.dryOnLand(dt);
            }else{
                boolean movingInWater=water.ownsRunner();
                fightInput(attacks>0,guard,live==null&&canAttack()&&!web.attached());
                if(pressedJump&&!movingInWater&&!combat.isAttacking()&&!melee.attacking()&&!melee.guarding()&&
                        !runner.beginFenceClimb(dx,dz,climbObstruction)&&!climbOnly)jumpTowardWindow(dx,dz,sn,-cs);
                for(int i=0;i<steps;i++){
                    float step=dt/steps;
                    rides.stepUnoccupied(step);
                    if(!runner.climb.active()&&vitals.alive()&&water.step(runner,dx,dz,step)){
                        runner.resetBackwardRun();
                        web.release();
                        if(!movingInWater){runner.clearBufferedJump();skeleton.afterRide();}
                        movingInWater=water.ownsRunner();
                        continue;
                    }
                    if(movingInWater)skeleton.afterRide();
                    movingInWater=false;
                    float startX=runner.x,startY=runner.y,startZ=runner.z;
                    boolean onGround=runner.grounded&&!runner.fallen;
                    float scale=combat.movementScale()*melee.movementScale();
                    web.steer(runner,dx,dz,step);
                    runner.stepOnFoot(dx*scale,dz*scale,sx,sy,step);
                    web.finishStep(runner,step);
                    if(runner.climb.active())water.dryOnLand(step);
                    else{
                        rides.guardWalker(runner,startX,startZ);
                        HatShop.guardWalker(runner,startX,startY,startZ);
                        elephant.guardWalker(runner,startX,startZ);
                        boolean recentered=chalkCircle.advance(runner,dx,dz,live==null&&vitals.alive());
                        if(recentered)skeleton.afterRide();
                        else if(live==null&&onGround&&runner.grounded&&!runner.fallen&&vitals.alive()){
                            float contact=npcs.playerSweep(startX,startY,startZ,runner.x,runner.y,runner.z,step);
                            if(contact>0f)runner.bodyBump(contact);
                            npcs.blockCourierWalker(runner,startX,startZ);
                        }
                    }
                    skeleton.update(world,runner,step);
                }
            }
            advanceFight(dt,live==null&&canAttack(),bladeOcclusion,fantasyContact,streetMelee);
            boolean targetsHero=live==null&&!pouring&&vehicle==null&&!mounted&&!water.ownsRunner()&&vitals.alive()&&runner.grounded&&!runner.fallen;
            couriers.update(dt,runner,scenario,targetsHero,rivalDamage);
        }
        if(!knewWeb&&world.foodCourtGlass.learned()){
            easterEggs.complete(EasterEggProgress.Egg.PLAZA_WEB);
            webNoticeTime=4.8f;
            rideNotice=null;noticeTime=0f;
            if(birthday.mark.riding()&&runner.foodCourtDeparture&&canSwingNow()){
                markWebAssist=1.55f;
                web.control(runner,true,webAimX,webAimZ,dt);
                if(web.attached())birthday.mark.beginWebCarry(runner);
            }
        }
        webNotice=timed==null&&webNoticeTime>0f;
        webAvailable=world.foodCourtGlass.learned()&&timed==null&&canSwingNow();
        impacts.advance(world,dt);
        boolean afloat=water.swimming()||water.riding();
        boolean npcOnFoot=vehicle==null&&!mounted&&!water.ownsRunner()&&vitals.alive();
        boolean storyOnFoot=npcOnFoot&&live==null;
        birthday.update(dt,runner,storyOnFoot,live!=null&&live.atVlad()?live.dance():1f);
        policeWindow.update(runner,storyOnFoot&&timed==null&&!insideGrishaHall()
                &&!runner.fallen&&!runner.climb.active()&&birthday.subtitle()==null);
        if(policeWindow.pollCompleted()){
            easterEggs.complete(EasterEggProgress.Egg.POLICE_WINDOW);
            outings.windowFinished();
        }
        if(timed==null){
            if(waitForClinicPreviewStep){
                EasterEggCheckpoint start=EasterEggCheckpoint.CLINIC;
                waitForClinicPreviewStep=Math.hypot(runner.x-start.x,runner.z-start.z)<.32;
            }
            clinic.update(cutsceneElapsed,runner,vitals.alive()&&!afloat&&!waitForClinicPreviewStep
                    &&!runner.fallen&&!runner.climb.active()&&birthday.subtitle()==null);
            elephant.advance(cutsceneElapsed);
            if(clinic.pollCompleted())easterEggs.complete(EasterEggProgress.Egg.CLINIC);
            if(elephant.pollCompleted())easterEggs.complete(EasterEggProgress.Egg.ELEPHANT);
            if(water.pollBoatDialogueCompleted())easterEggs.complete(EasterEggProgress.Egg.BOAT);
        }
        boatSpeechOffset=timed==null?water.boatLineSeconds():0f;
        boatSpeech=timed==null?water.boatLine():null;
        birthday.approach(runner,storyOnFoot||mounted&&live==null&&vitals.alive()
                &&birthday.stage()==BirthdayScenario.Stage.DENIS_ROUTE);
        NpcSystem.Actor vlad=birthday.vladActor();
        if(live!=null&&live.atMark())birthday.mark.direct(live,runner,dt);
        updateSeryogaPasser(live,dt);
        boolean crowdCanCall=live==null||live.allowsCrowd();
        vladCrowd.update(elapsed,runner,vlad,crowdCanCall,birthday.mark.guest()!=null);
        updateVladDeparture(live,dt,npcOnFoot,Math.hypot(sx,sy)>.045||interact);
        mounted=birthday.mark.riding();
        NpcSystem.Actor mark=birthday.mark.actor();
        LiveCutscene.Speaker speaker=live==null?LiveCutscene.Speaker.NONE:live.speaker();
        NpcSystem.Actor speakingGirl=birthday.mark.guest();
        if(speakingGirl==null)speakingGirl=vladCrowd.girl(VladCrowd.GUEST);
        if(vlad!=null){
            vlad.storyCheer=speaker==LiveCutscene.Speaker.VLAD?.43f:0f;
            float glance=0f;
            if(speaker==LiveCutscene.Speaker.VLAD&&live.shot==LiveCutscene.Shot.VLAD_RETURN&&speakingGirl!=null){
                double bearing=Math.atan2(speakingGirl.x-vlad.x,vlad.z-speakingGirl.z);
                glance=(float)Math.max(-.73,Math.min(.73,Math.IEEEremainder(bearing-vlad.heading,2*Math.PI)));
            }
            vlad.lookYaw+=(glance-vlad.lookYaw)*Math.min(1f,dt*7f);
        }
        if(speakingGirl!=null&&speaker==LiveCutscene.Speaker.GIRL)speakingGirl.storyCheer=.67f;
        npcs.updateResidentClock(day.minuteOfDay());
        if(npcOnFoot&&live==null&&heldVoiceListener>=0){
            NpcSystem.Actor listening=encounters.listener(runner,heldVoiceListener);
            if(listening!=null)npcs.focusConversation(listening,runner.x,runner.z);
        }
        npcs.step(dt,runner.x,runner.y,runner.z,npcOnFoot&&live==null,runner.fallen?0f:runner.speed,runner.phase,runner.grounded,rivalDamage);
        synchronized(rides){
            mobility.step(runner,dt,timed==null&&vitals.alive());
            if(vehicle!=rides.active){
                vehicle=rides.active;
                changeRide(vehicle);
                skeleton.afterRide();
                npcOnFoot=vehicle==null&&!mounted&&!water.ownsRunner()&&vitals.alive();
            }
        }
        outings.step(runner,dt,timed==null&&live==null&&vitals.alive()&&vehicle==null&&!mounted&&!insideGrishaHall());
        int painting=scenario&&npcOnFoot&&!runner.climb.active()&&runner.speed<.22f&&Math.hypot(sx,sy)<.09f
                ?couriers.paintingAt(runner):-1;
        if(painting<0)paintAction=false;
        if(couriers.progress.paint(painting,holdAction&&paintAction,dt)){
            rideNotice="Точка теперь принадлежит Яндекс Лавке";noticeTime=3.2f;
        }
        paintProgress=couriers.progress.paintFraction(painting);
        if(paintProgress>0f){
            TerritorySystem.Site site=TerritorySystem.site(painting);
            float heading=(float)Math.atan2(site.x-runner.x,runner.z-site.z);
            float angle=heading-runner.heading;
            runner.heading+=(float)Math.atan2(Math.sin(angle),Math.cos(angle))*Math.min(1f,dt*10f);
        }
        FenceClimb climb=runner.climb;
        boolean climbing=climb.active();
        if(climbing){
            fencePose.update(climb.progress(),skeleton.uniforms,runner.x,runner.y,runner.z,runner.heading,
                    climb.railX(),climb.railY(),climb.railZ(),climb.landingY());
        }else fencePose.clearHands();
        npcPassenger=rides.residentPassenger();
        NpcSystem.Actor driver=npcPassenger&&timed==null&&vitals.alive()?npcs.driveListener():null;
        encounters.setPassengerDriver(driver);
        encounters.update(dt,runner,live==null&&npcOnFoot&&vitals.alive(),scenario);
        NpcSystem.Actor listener=timed!=null||!voiceDetectionEnabled||!vitals.alive()?null:
                driver!=null?driver:npcOnFoot?encounters.listener(runner,heldVoiceListener):null;
        voiceListenerId=listener==null?-1:listener.id;
        voiceListener=listener==null?null:NpcDialogue.Actor.forIndex(listener.dialoguePersona).displayName();
        voiceNearby=listener!=null;
        if(utterance!=null&&(voiceNearby||utteranceListener>=0&&timed==null&&(npcOnFoot||driver!=null)))
            encounters.hearPlayer(runner,utterance,utteranceListener);
        encounters.updateOutingConversation(runner,utterance==null&&!voiceInProgress&&timed==null&&live==null&&npcOnFoot);
        encounters.updateAutonomy(dt,runner,!voiceInProgress&&timed==null&&live==null&&npcOnFoot&&vitals.alive(),day.minuteOfDay());
        lookHold=Math.max(0,lookHold-dt);noticeTime=Math.max(0,noticeTime-dt);
        if(noticeTime==0)rideNotice=null;
        if(vehicle!=null&&lookHold==0&&Math.abs(vehicle.speed)>.35f){
            float diff=vehicle.heading-yaw;
            yaw+=(float)Math.atan2(Math.sin(diff),Math.cos(diff))*(float)-Math.expm1(-2.3f*dt);
            sn=(float)Math.sin(yaw);cs=(float)Math.cos(yaw);
        }
        float response=(float)-Math.expm1(-11f*dt);
        interiorLight+=((world.interiorAt(runner.x,runner.z)?1f:0f)-interiorLight)*response;
        float turn=Math.max(-1,Math.min(1,runner.turnRate/5f))*Math.min(1,runner.speed/5.8f);
        float drive=Math.max(-1,Math.min(1,(runner.speed-priorSpeed)/Math.max(.0001f,8f*dt)));
        turnWeight+=(turn-turnWeight)*response;driveWeight+=(drive-driveWeight)*response;
        if(npcOnFoot)audio.footsteps(runner,map);
        boolean inCar=vehicle!=null&&vehicle.kind==RideSystem.Kind.CAR;
        boolean onMotorcycle=vehicle!=null&&vehicle.kind==RideSystem.Kind.MOTORCYCLE;
        float motorcyclePace=onMotorcycle?Math.min(1f,vehicle.groundSpeed()/vehicle.kind.topSpeed):0f;
        motorPitch=onMotorcycle?.87f+.48f*motorcyclePace:1f;
        if(onMotorcycle){
            float engine=.42f+.30f*motorcyclePace;
            motorVolumeLeft=Math.max(engine,motorVolumeLeft);
            motorVolumeRight=Math.max(engine,motorVolumeRight);
        }
        boolean diving=roofHay.active();
        float diveView=roofHay.cameraWeight();
        float hayView=roofHay.landingFraming(runner.y);
        float landingSpan=hayView*Math.min(20f,Math.max(0f,runner.y+.85f-roofHay.hayFloor-RoofHayLeap.HAY_HEIGHT));
        float flightSpeed=(float)Math.hypot(runner.vx,runner.vz);
        boolean swinging=web.attached();
        float swingView=swinging?.40f+.60f*Math.min(1f,flightSpeed/10f):0f;
        webCameraBlend+=(swingView-webCameraBlend)*(float)-Math.expm1(-5f*dt);
        float motionFollow=webCameraBlend*(1f-Math.min(1f,lookHold*2.5f));
        if(swinging&&flightSpeed>2.25f&&motionFollow>0f){
            float flightYaw=(float)Math.atan2(runner.vx,-runner.vz);
            float difference=flightYaw-yaw;
            float angle=(float)Math.atan2(Math.sin(difference),Math.cos(difference));
            yaw+=Math.max(-.78f,Math.min(.78f,angle))*(float)-Math.expm1(-1.55f*motionFollow*dt);
        }
        float gameplayYaw=yaw;
        if(diveView>0f){
            // Look across the fall from the open side of the facade.
            float difference=roofHay.leap.heading+2.10f-yaw;
            gameplayYaw+=(float)Math.atan2(Math.sin(difference),Math.cos(difference))*diveView;
        }
        float viewSin=(float)Math.sin(gameplayYaw),viewCos=(float)Math.cos(gameplayYaw);
        float chasePitch=pitch+(mounted?.17f:inCar?.13f:vehicle!=null?.065f:0);
        if(vehicle!=null)chasePitch+=impacts.cameraPitch();
        float swingPitch=.34f-.12f*Math.max(-1f,Math.min(1f,runner.vy/8f));
        chasePitch+=(swingPitch-chasePitch)*.85f*motionFollow;
        chasePitch+=(.39f+.105f*hayView-chasePitch)*diveView;
        float horizontal=(float)Math.cos(chasePitch),vertical=(float)Math.sin(chasePitch);
        float leadResponse=(float)-Math.expm1(-5.8f*dt);
        float glance=desiredDistance<2.1f?0f:.112f;
        float swingGlance=Math.min(.093f,1.18f/Math.max(1f,flightSpeed));
        glance+=(swingGlance-glance)*webCameraBlend;
        leadX+=(runner.vx*glance-leadX)*leadResponse;
        leadZ+=(runner.vz*glance-leadZ)*leadResponse;
        float portrait=Math.max(0,Math.min(1,(2.6f-desiredDistance)/1.72f));
        float floor=water.ownsRunner()?runner.y:world.floorNear(runner.x,runner.z,runner.y);
        if(Float.isInfinite(floor))floor=runner.y;
        float target=1.1f+.53f*portrait+floor+(runner.y-floor)*.78f+runner.stepOffset-runner.tip*.32f;
        if(climbing)target=runner.y+.90f+fencePose.uniforms[9]+.23f+.39f*portrait;
        if(afloat)target=water.level()+(water.riding()?1.0f:.58f)+.33f*portrait;
        if(vehicle!=null)target=runner.y+(inCar?1.57f:1.22f);
        if(mounted)target=runner.y+1.50f;
        if(diving){
            float bodyY=runner.y+1.02f+Math.max(-.46f,runner.vy*.014f);
            // Open the shot toward the landing as both the crown and the body come into view.
            float diveTarget=bodyY-.30f*landingSpan;
            target+=(diveTarget-target)*diveView;
        }
        cameraY+=(target-cameraY)*(float)-Math.expm1(-8.4f*dt);
        // Use the moving body as the focus, with a short lead into the flight path.
        float originY=cameraY+(target-cameraY)*Math.max(diveView,.89f*webCameraBlend);
        float diveLeadX=.30f*(1f-hayView)*(float)Math.sin(roofHay.leap.heading)
                +(RoofHaySite.HAY_X-runner.x)*hayView;
        float diveLeadZ=-.30f*(1f-hayView)*(float)Math.cos(roofHay.leap.heading)
                +(RoofHaySite.HAY_Z-runner.z)*hayView;
        float pivotX=runner.x+leadX+(diveLeadX-leadX)*diveView;
        float pivotZ=runner.z+leadZ+(diveLeadZ-leadZ)*diveView;
        if(cameraSolid(pivotX,pivotZ,.20f,Math.max(originY,cameraFloor(pivotX,pivotZ)+.25f))){
            pivotX=runner.x;pivotZ=runner.z;
        }
        if(cameraSolid(pivotX,pivotZ,ChaseCamera.RADIUS,Math.max(originY,cameraFloor(pivotX,pivotZ)+.25f)))
            originY=runner.y+1.10f;
        float requested=vehicle==null?desiredDistance:Math.max(inCar?4.4f:2.5f,desiredDistance+(inCar?2.15f:.65f));
        if(onMotorcycle)requested=Math.max(3.7f,desiredDistance+.85f)+.65f*motorcyclePace;
        if(mounted)requested=Math.max(4.35f,desiredDistance+.65f)+(birthday.mark.guest()!=null?.35f:0f);
        requested+=(.85f+Math.max(0f,4.45f-requested))*webCameraBlend;
        requested+=(5.12f+.76f*landingSpan-requested)*diveView;
        float backX=-viewSin*horizontal,backZ=viewCos*horizontal;
        camera.place(cameraObstacles,cameraSupport,pivotX,originY,pivotZ,backX,vertical,backZ,requested,dt);
        boolean directed=live!=null&&placeDirectedCamera(live,live.atMark()?mark:vlad,pivotX,pivotZ,dt);
        ChaseCamera shown=directed?directedCamera:camera;
        float focusX=directed?shotPosition[3]:pivotX,focusZ=directed?shotPosition[5]:pivotZ;
        float eyeX=shown.eyeX,eyeY=shown.eyeY,eyeZ=shown.eyeZ;
        float shownYaw=directed?(float)Math.atan2(focusX-eyeX,eyeZ-focusZ):gameplayYaw;
        float rightX=directed?(float)Math.cos(shownYaw):viewCos,rightZ=directed?(float)Math.sin(shownYaw):viewSin;
        impactAudio.frame(dt,eyeX,eyeY,eyeZ,rightX,rightZ);
        playVladVoice(live,eyeX,eyeY,eyeZ,rightX,rightZ);
        if(shown.distance>.001f)Matrix.setLookAtM(view,0,eyeX,eyeY,eyeZ,focusX,shown.targetY,focusZ,0,1,0);
        else Matrix.setLookAtM(view,0,eyeX,eyeY,eyeZ,eyeX-backX,eyeY-vertical,eyeZ-backZ,0,1,0);
        float lens=.53171f;
        float widen=directed?0f:(3.5f+3.5f*hayView)*diveView+6f*webCameraBlend+4f*motorcyclePace;
        if(widen>.01f){
            float fov=56f+widen;
            Matrix.perspectiveM(travelProjection,0,fov,aspect,.075f,350);
            Matrix.multiplyMM(vp,0,travelProjection,0,view,0);
            lens=(float)Math.tan(Math.toRadians(fov*.5f));
        }else Matrix.multiplyMM(vp,0,proj,0,view,0);
        frustum();
        boolean carryingBucket=npcOnFoot&&!climbing&&!diving&&birthday.stage()==BirthdayScenario.Stage.CANAL_DOUSE;
        if(carryingBucket){
            float[] hands=fencePose.hands;
            hands[0]=.094f;hands[4]=-.094f;
            hands[1]=hands[5]=1.045f;
            hands[2]=hands[6]=-.50f;
            hands[3]=hands[7]=1f;
        }
        boolean holding=paintProgress==0f&&!climbing&&!diving&&!web.attached()&&webGripBlend<.08f
                &&npcOnFoot&&inventory.isEquipped()&&!carryingBucket&&!pouring&&!MarkNoteProp.visible(live);
        combat.applyPose(skeleton.uniforms,combatPose,holding);
        melee.applyPose(combatPose);
        if(paintProgress>0f){
            combatPose[16]=1.09f+.13f*(float)Math.sin(paintProgress*14f);
            combatPose[17]=.72f;
            combatPose[18]=.12f;
        }
        if(live!=null&&live.atHatShop())HatShop.poseDenis(live.seconds(),live.cameraWeight(),combatPose);
        if(live!=null&&live.shot==LiveCutscene.Shot.CHALK_CIRCLE)
            ChalkCircle.poseDenis(live.seconds(),live.cameraWeight(),combatPose);
        float pet=live==null?0f:live.markPet();
        if(pet>0f){
            combatPose[9]-=.18f*pet;
            combatPose[12]-=.27f*pet;
            combatPose[16]=1.01f*pet;
            combatPose[17]=.27f*pet;
        }
        boolean ashtrayScene=live!=null&&live.atSeryoga();
        boolean seatedSeryoga=live==null&&birthday.stage().hasSeatedSeryoga()
                &&birthdayProps.ashtrayVisible(this,eyeX,eyeZ);
        if(ashtrayScene){
            float reach=live.seryogaReach();
            poseSeryoga(live.seryogaTransfer());
            combatPose[9]-=.15f*reach;
            combatPose[12]-=.28f*reach;
            if(reach>0f){
                float c=(float)Math.cos(runner.heading),s=(float)Math.sin(runner.heading);
                float hx=seryogaPose[0]-runner.x,hz=seryogaPose[2]-runner.z;
                fencePose.hands[0]=c*hx+s*hz-.022f;
                fencePose.hands[1]=seryogaPose[1]+.10f-runner.y;
                fencePose.hands[2]=-s*hx+c*hz;
                fencePose.hands[3]=reach;
            }
        }
        markNote.pose(live,mark,runner,combatPose,fencePose.hands);
        swimPose.update(water,runner,dt,combatPose);
        float bodyTop=mounted?Runner.MOUNT_HEIGHT:afloat?swimPose.bodyTop():ChaseCamera.STANDING_BODY_TOP;
        float coverage=shown.actorCoverage(runner.x,runner.y,runner.z,bodyTop);
        if(directed&&ashtrayScene&&!live.finishedForSave())coverage=Math.min(coverage,
                seryogaStaging.heroCoverage(eyeX,eyeZ,runner.x,runner.z));
        if(seatedSeryoga){
            float distance=(float)Math.hypot(runner.x-BirthdayScenario.ASHTRAY_X,runner.z-BirthdayScenario.ASHTRAY_Z);
            float near=1f-SeryogaStaging.ease(1.65f,2.45f,distance);
            float clear=SeryogaStaging.seatCoverage(eyeX,eyeZ,runner.x,runner.z);
            coverage=Math.min(coverage,1f-.78f*near*(1f-clear));
        }
        boolean carryingMark=mounted&&birthday.mark.carryingOnWeb();
        float[] rig=carryingMark&&web.attached()?birthday.mark.webCarryPose(runner,web.anchorX,web.anchorY,web.anchorZ)
                :mounted?birthday.mark.pose(runner):vehicle==null?swimPose.uniforms:rides.riderPose();
        if(climbing)rig=fencePose.uniforms;
        if(diving)roofHay.applyPose(rig);
        outingPose.apply(outings,runner,rig,fencePose.hands);
        updateWebGrip(rig,!diving&&!climbing&&!mounted&&!afloat&&vehicle==null&&live==null&&!carryingBucket
                &&vitals.alive()&&!runner.fallen,dt);
        float tip=diving?0f:runner.tip, actorY=runner.y;
        glEnable(GL_DEPTH_TEST);glUseProgram(program);
        glUniform4fv(actorDay,1,lighting,0);glUniform2f(actorWetness,water.clothingWet(),water.hairWet());
        glUniform2f(waterPoseLocation,diving?roofHay.visualPitch():climbing?0f:swimPose.pitch(),
                diving?roofHay.visualLift():climbing?0f:swimPose.lift());
        glUniform1f(actorInteriorLight,interiorLight);
        glUniform1f(bikeRigUniform,mounted||vehicle!=null&&!inCar?1:0);
        glUniformMatrix4fv(matrix,1,false,vp,0);
        glUniform3f(eye,eyeX,eyeY,eyeZ);
        glUniform4f(actor,runner.x,runner.z,runner.heading,actorY);
        glUniform4f(gait,runner.phase,runner.stride,runner.runBlend,climbing||runner.grounded?0:1);
        glUniform2f(balance,turnWeight,driveWeight);
        glUniform4fv(skeletonLocation,8,rig,0);
        glUniform4fv(fenceHandsUniform,2,fencePose.hands,0);
        float crouch=climbing||mounted||water.ownsRunner()?0:runner.compression+(runner.grounded?0:.48f)+runner.tip*.13f;
        glUniform3f(pose,tip,crouch,floor);
        if(!vertexArrays){glEnableVertexAttribArray(p);glEnableVertexAttribArray(uv);glEnableVertexAttribArray(col);}
        glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,bodyTexture);
        glBindFramebuffer(GL_FRAMEBUFFER,shadowTarget);glViewport(0,0,SHADOW_SIZE,SHADOW_SIZE);
        glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glUniform1f(shadow,1);
        glUniform1f(actorCoverageUniform,1);
        for(Mesh m:heroShadow)m.draw(p,uv,col);
        glBindFramebuffer(GL_FRAMEBUFFER,0);glViewport(0,0,width,height);
        float eyePitch=shown.distance>.001f?
                (float)Math.atan2(eyeY-shown.targetY,Math.hypot(eyeX-focusX,eyeZ-focusZ)):chasePitch;
        drawBackdrop(eyeX,eyeY,eyeZ,shownYaw,eyePitch,lens,0f,lighting,now,true,null,
                runner.x,runner.z,runner.heading,afloat?water.level()-3:runner.y);
        glUseProgram(program);glUniform1f(shadow,0);
        glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,bodyTexture);
        BirthdayStageData.Frame pourFrame=pouring&&stageData!=null?stageData.sample(timed.seconds()):null;
        if(pourFrame!=null){
            stageProps.draw(vp,lighting,eyeX,eyeY,eyeZ,stageData,pourFrame,false);
            if(pourFrame.hero.present&&coverage>0f)drawAuthoredHero(pourFrame.hero,lighting,eyeX,eyeY,eyeZ,false);
            drawAuthoredCast(pourFrame,lighting,eyeX,eyeY,eyeZ,false);
        }else if(coverage>0){
            if(!vertexArrays){glEnableVertexAttribArray(p);glEnableVertexAttribArray(uv);glEnableVertexAttribArray(col);}
            glUniform1f(actorCoverageUniform,coverage);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            for(Mesh m:hero)m.draw(p,uv,col);
            if(live!=null&&live.atSeryoga()?live.seryogaTransfer()>=1f:birthday.stage().hasPocketSeryoga())
                for(Mesh m:seryogaPocket)m.draw(p,uv,col);
            glDisable(GL_BLEND);
        }
        rideRenderer.draw(this,eyeX,eyeY,eyeZ);
        if(!vertexArrays){glDisableVertexAttribArray(p);glDisableVertexAttribArray(uv);glDisableVertexAttribArray(col);}
        npcRenderer.draw(this,npcs,eyeX,eyeY,eyeZ,lighting);
        birthdayProps.drawDaily(this,npcRenderer,outingPose,eyeX,eyeZ,lighting);
        markNote.draw(vp,lighting);
        if(ashtrayScene)drawSeryoga(live,eyeX,eyeY,eyeZ,0f);
        else if(seatedSeryoga){
            poseSeryoga(0f);
            drawSeryoga(null,eyeX,eyeY,eyeZ,(now/1_000_000L%60_000L)*.001f);
        }
        birthdayProps.draw(this,birthday.stage(),eyeX,eyeZ,lighting);
        hatShopRenderer.draw(this,npcRenderer,runner,live,eyeX,eyeY,eyeZ,lighting,now);
        elephantRenderer.draw(this,elephant,eyeX,eyeY,eyeZ,lighting);
        chalkRenderer.draw(this,eyeX,eyeY,eyeZ,lighting,live);
        fishermanRenderer.drawIdle(this,npcRenderer,eyeX,eyeY,eyeZ,lighting);
        if(carryingBucket&&coverage>0f)birthdayProps.drawCarriedBucket(this,runner,lighting);
        birthdayProps.drawFacades(this,eyeX,eyeY,eyeZ,lighting);
        if(waterRenderer!=null){
            waterRenderer.draw(vp,water,swimPose,runner,eyeX,eyeY,eyeZ,lighting);
            waterRenderer.drawPassenger(this,npcRenderer,water,eyeX,eyeY,eyeZ,lighting);
        }
        if(pourFrame!=null)stageProps.draw(vp,lighting,eyeX,eyeY,eyeZ,stageData,pourFrame,true);
        float daylight=1f-.68f*lighting[0];
        impactRenderer.draw(this,impacts,eyeX,eyeY,eyeZ,daylight);
        itemRenderer.drawPickup(vp,inventory,daylight,eyeX,eyeY,eyeZ);
        if(holding&&coverage>0)
            itemRenderer.drawHeld(vp,combat,rig,runner.x,actorY,runner.z,runner.heading,tip,daylight,coverage);
        if(scenario)territoryRenderer.draw(this,couriers.progress,eyeX,eyeZ,daylight,paintProgress>0f?painting:-1);
        if(holding)bladeTrailRenderer.draw(vp,combat.trail);
        foodCourtRenderer.draw(this,world.foodCourtGlass,eyeX,eyeY,eyeZ,daylight);
        if(web.attached())drawWeb(rig,carryingMark,actorY,eyeX,eyeY,eyeZ);
        hudX=runner.x;hudZ=runner.z;hudYaw=gameplayYaw;hudHeading=runner.heading;
        territoryStatus=scenario?couriers.status(inventory.isEquipped()):null;
        RideSystem.Vehicle nearby=vehicle==null&&!mounted&&!water.ownsRunner()?rides.nearby(runner):null;
        nearRide=nearby==null?null:nearby.kind;riding=vehicle==null?null:vehicle.kind;
        markRiding=mounted;
        rideKph=mounted?Math.round(runner.speed*3.6f):vehicle==null?0:Math.round(vehicle.groundSpeed()*3.6f);
        boolean chasingMark=mark!=null&&birthday.stage().chasingMark();
        markGoalX=chasingMark?mark.x:Float.NaN;
        markGoalZ=chasingMark?mark.z:Float.NaN;
        inWater=water.ownsRunner();paddling=water.riding();swimStamina=water.stamina();
        attackAvailable=live==null&&!pouring&&paintProgress==0f&&canAttack();
        actionLabel=pouring?null:interactionLabel(vehicle,nearby);
        atEdge=!World.inside(world.boundary,runner.x+dx*1.4f,runner.z+dz*1.4f);
        if(++frames==2)Log.i("PearlWalk","first frames, GL error="+glGetError());
        if(timed!=null)timed.frameRendered();
    }

    boolean insideGrishaHall(){return hallRemaining>=0;}
    void applyHallOpponentPose(NpcSystem.Actor actor,float[] rig,float[] extra){hall.applyOpponentPose(actor,rig,extra);}

    Runner locationForSave(){return hallReturn==null?runner:hallReturn;}

    private void enterGrishaHall(){
        try{
            if(hall==null)hall=new GrishaHall(context);
            if(hallSet==null){
                try(InputStream asset=context.getAssets().open("story/grisha_hall.bin")){
                    hallSet=BirthdayStageData.read(asset);
                }
            }
            authoredProps();
        }catch(Exception failure){
            Log.e("PearlWalk","Cannot open Grisha's playable hallway",failure);
            rideNotice="Подъезд не загрузился";noticeTime=2.4f;
            return;
        }
        if(!birthday.interact(runner,vitals.alive()))return;
        inventory.receiveBlades();
        rideNotice="Прыжок + удар · Блок + удар";noticeTime=8.5f;
        hallReturn=runner;
        runner=hall.enter();
        hallRemaining=hall.remaining();
        hallFighting=hallGrabbed=false;
        cancelFight();
        hallMoves.reset();
        skeleton.afterRide();
        yaw=runner.heading;
        pitch=.38f;
        hallCamera.distance=3.30f;
        actionLabel=null;
        atEdge=false;
        territoryStatus=null;
        voiceListener=null;
        voiceListenerId=heldVoiceListener=-1;
        voiceNearby=false;
        attackAvailable=true;
        hudX=runner.x;hudZ=runner.z;hudHeading=hudYaw=runner.heading;
    }

    private void abandonGrishaHall(){
        if(insideGrishaHall())cancelFight();
        hallReturn=null;
        hallFighting=hallGrabbed=false;
        hallDoorTarget=null;
        hallDoorObjective=hallDoorCaption=hallMoveLabel=null;
        hallMoves.reset();
        hallDoorCue=0;
        hallDoorAudioLevel=hallKnockViewBlend=0f;
        hallRemaining=-1;
    }

    private void leaveGrishaHall(boolean defeated,LiveCutscene timed){
        Runner outside=hallReturn;
        abandonGrishaHall();
        runner=outside;
        if(defeated)vitals.respawn();
        else birthday.finishHall();
        if(timed!=null&&timed.shot==LiveCutscene.Shot.GRISHA_HALL)timed.requestSkip();
        resetBirthdayView(outside.heading,.035f,3.85f);
    }

    private void playHallFrame(long now,float dt,float sx,float sy,boolean jump,int attacks,
                               boolean guard,boolean guardedAttack,int interactions,boolean respawn,LiveCutscene timed){
        synchronized(rides){
            if(!vitals.alive()&&respawn){
                leaveGrishaHall(true,timed);
                return;
            }
            if(vitals.alive()&&interactions>0){
                if(hall.nearExit(runner)){
                    leaveGrishaHall(false,timed);
                    return;
                }
                for(int i=0;i<interactions;i++)hall.knock(runner);
            }
            float s=(float)Math.sin(yaw),c=(float)Math.cos(yaw);
            float dx=vitals.alive()?sx*c+sy*s:0f,dz=vitals.alive()?sx*s-sy*c:0f;
            boolean struggle=hall.struggle(attacks);
            boolean free=vitals.alive()&&!runner.fallen&&!hall.grabbed()&&!hall.knocking();
            boolean fighting=free&&hall.remaining()>0;
            boolean guarding=fighting&&(guard||(attacks>0&&guardedAttack));
            boolean neutral=!combat.isAttacking()&&!melee.attacking()&&!hallMoves.active();
            if(jump&&free&&neutral&&!guarding)runner.jump(dx,dz);
            boolean attack=!struggle&&attacks>0&&fighting;
            if(attack&&neutral){
                if(hallMoves.start(runner,guardedAttack))cancelNormalAttack();
                else if(guardedAttack&&runner.grounded){
                    rideNotice="Резонанс восстанавливается";noticeTime=1.6f;
                }
            }
            fightInput(attack&&!guardedAttack,guard,fighting&&!hallMoves.active()&&canAttack());
            int steps=Math.max(1,(int)Math.ceil(dt*120));
            float step=dt/steps;
            float scale=hall.grabbed()?.24f:combat.movementScale()*melee.movementScale()*hallMoves.movementScale();
            for(int i=0;i<steps;i++){
                if(!hall.stepDoor(runner,step))runner.stepOnFoot(dx*scale,dz*scale,sx,sy,step);
                skeleton.update(hall.world,runner,step);
            }
            int health=vitals.health();
            if(timed==null||timed.shot!=LiveCutscene.Shot.GRISHA_HALL||timed.finished())
                hall.provokeOnApproach(runner,vitals);
            hall.step(dt,runner,vitals,melee);
            if(vitals.health()<health)audio.meleeContact();
            hallGrabbed=hall.grabbed();
            boolean eligible=!hallGrabbed&&hall.remaining()>0&&vitals.alive()&&!hall.knocking();
            HallMoves.Move impact=hallMoves.advance(dt,eligible,runner,hall.areaContact);
            if(impact==HallMoves.Move.RESONANCE)audio.bladeSweep(true);
            else if(impact==HallMoves.Move.LANDING)audio.meleeContact();
            advanceFight(dt,eligible&&!hallMoves.active()&&canAttack(),hall.bladeOcclusion,hall.bladeContact,hall.meleeContact);
            hallRemaining=hall.remaining();
            hallFighting=hall.fighting()&&vitals.alive();
            noticeTime=Math.max(0,noticeTime-dt);
            if(noticeTime==0)rideNotice=null;
            attackAvailable=vitals.alive()&&hallRemaining>0;
            hallMoveLabel=null;
            if(attackAvailable&&!hallGrabbed&&!hallMoves.active()){
                if(!runner.grounded&&!guard)hallMoveLabel="Удар сверху";
                else if(runner.grounded&&guard)hallMoveLabel="Резонанс";
            }
            hallDoorObjective=hallRemaining==0?hall.doorObjective(runner):null;
            hallDoorCaption=hall.doorCaption();
            hallDoorAudioLevel=hall.doorAudioLevel(runner);
            hallDoorCue=hall.doorCue();
            actionLabel=vitals.alive()?(hall.nearExit(runner)?"Выйти из подъезда":hall.doorAction(runner)):null;
            hudX=runner.x;hudZ=runner.z;hudHeading=runner.heading;hudYaw=yaw;
            drawHall(now,dt,inventory.isEquipped()&&vitals.alive());
        }
        frames++;
        if(timed!=null)timed.frameRendered();
    }

    private void fightInput(boolean attack,boolean guard,boolean eligible){
        melee.guard(guard&&eligible);
        if(melee.guarding()&&combat.isAttacking())combat.cancelAttack();
        if(!attack||!eligible||melee.guarding())return;
        if(inventory.isEquipped())combat.requestAttack(inventory,true);
        else melee.attack();
    }

    private void cancelFight(){
        cancelNormalAttack();
        hallMoves.cancel();
    }

    private void cancelNormalAttack(){
        combat.cancelAttack();
        melee.cancel();
    }

    private void advanceFight(float dt,boolean eligible,HeroCombat.BladeOcclusion occlusion,
                              HeroCombat.FantasyContact bladeContact,HeroMelee.Contact meleeContact){
        if(!eligible)melee.guard(false);
        combat.advance(dt,inventory,eligible&&!melee.guarding(),runner.x,runner.y,runner.z,runner.heading,
                runner.tip,skeleton.uniforms,occlusion,bladeContact);
        if(melee.advance(dt,eligible&&!inventory.isEquipped(),runner,meleeContact))audio.meleeContact();
        int sweep=combat.takeSweepCue();
        if(sweep!=0)audio.bladeSweep(sweep==2);
        if(combat.takeContactCue())audio.bladeContact();
    }

    private void drawHall(long now,float dt,boolean holding){
        boolean knocking=hall.knocking();
        if(knocking)holding=false;
        hallKnockViewBlend+=((knocking?1f:0f)-hallKnockViewBlend)*Math.min(1f,dt*7f);
        // Frame the raised right hand from over Denis's right shoulder.
        float offset=-.42f-yaw;
        float viewYaw=yaw+hallKnockViewBlend*(float)Math.atan2(Math.sin(offset),Math.cos(offset));
        float s=(float)Math.sin(viewYaw),c=(float)Math.cos(viewYaw);
        float aimPitch=Math.max(.30f,Math.min(.84f,pitch));
        float vertical=(float)Math.sin(aimPitch),horizontal=(float)Math.cos(aimPitch);
        float focusY=runner.y+(runner.fallen?.75f:1.26f);
        hallCamera.place(hallWalls,hallFloor,runner.x,focusY,runner.z,-s*horizontal,vertical,c*horizontal,
                Math.min(3.30f,desiredDistance),dt);
        float ex=hallCamera.eyeX,ey=hallCamera.eyeY,ez=hallCamera.eyeZ;
        if(hallCamera.distance>.001f)Matrix.setLookAtM(view,0,ex,ey,ez,runner.x,hallCamera.targetY,runner.z,0f,1f,0f);
        else Matrix.setLookAtM(view,0,ex,ey,ez,ex+s*horizontal,ey-vertical,ez-c*horizontal,0f,1f,0f);
        Matrix.perspectiveM(stageProjection,0,64f,aspect,.035f,25f);
        Matrix.multiplyMM(vp,0,stageProjection,0,view,0);frustum();
        hallDoorTarget=vitals.alive()?hall.doorTarget(runner,vp):null;
        try{authoredProps();}catch(java.io.IOException failure){
            Log.e("PearlWalk","Cannot reload the hallway geometry",failure);
            leaveGrishaHall(true,liveCutscene);
            return;
        }
        BirthdayStageData.Frame room=hallSet.sample(0f);
        room.propCount=0;
        float lens=(float)Math.tan(Math.toRadians(32));
        drawBackdrop(ex,ey,ez,viewYaw,aimPitch,lens,0f,room.lighting,now,false,null,
                runner.x,runner.z,runner.heading,runner.y);
        stageProps.draw(vp,room.lighting,ex,ey,ez,hallSet,room,false);
        BirthdayStageData.Hero heroPose=room.hero;
        heroPose.base[0]=runner.x;heroPose.base[1]=runner.y;heroPose.base[2]=runner.z;
        heroPose.base[3]=runner.heading;heroPose.base[4]=runner.tip;heroPose.base[5]=heroPose.base[6]=1f;
        heroPose.pocket=true;
        combat.applyPose(skeleton.uniforms,heroPose.rig,holding);
        melee.applyPose(heroPose.rig);
        hallMoves.applyPose(heroPose.rig);
        hall.applyGrabPose(heroPose.rig);
        if(knocking)hall.applyKnockPose(runner,heroPose.rig,heroPose.hands);
        drawAuthoredHero(heroPose,room.lighting,ex,ey,ez,true);
        npcRenderer.draw(this,hall.cast,ex,ey,ez,room.lighting);
        hallPulse.draw(vp,hallMoves);
        if(holding){
            float daylight=1f-.68f*room.lighting[0];
            itemRenderer.drawHeld(vp,combat,heroPose.rig,runner.x,runner.y,runner.z,runner.heading,
                    runner.tip,daylight,1f);
            bladeTrailRenderer.draw(vp,combat.trail);
        }
        stageProps.draw(vp,room.lighting,ex,ey,ez,hallSet,room,true);
    }

    BirthdayStageProps authoredProps() throws java.io.IOException {
        if(!stagePropsLoaded){
            stageProps.load(context);
            stagePropsLoaded=true;
        }
        return stageProps;
    }

    private void prepareAuthoredCutscene(LiveCutscene live){
        try{
            authoredProps();
            if(live.shot==LiveCutscene.Shot.CANAL_FISHERMAN)stageData=fishermanRenderer.load(this);
            else try(InputStream data=context.getAssets().open("story/"+live.shot.id+".bin")){
                stageData=BirthdayStageData.read(data);
            }
            if(live.shot==LiveCutscene.Shot.GRISHA_BALCONY)prepareGrishaLanding(stageData.sample(live.shot.duration));
            if(live.shot==LiveCutscene.Shot.CANAL_BUCKET||live.poursWater()){
                synchronized(rides){
                    if(placeCanalPourStance()&&!live.poursWater())
                        resetBirthdayView(BirthdayScenario.CANAL_POUR_YAW+.58f,.20f,3.85f);
                }
            }
            // The actors in the 3D set cast their own contact shadows.
            glBindFramebuffer(GL_FRAMEBUFFER,shadowTarget);
            glClearColor(0,0,0,0);
            glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
            glBindFramebuffer(GL_FRAMEBUFFER,0);
        }catch(Exception failure){
            stageData=null;
            Log.e("PearlWalk","Cannot stage "+live.shot.id,failure);
            live.requestSkip();
        }
    }

    private void drawAuthoredCutscene(LiveCutscene live,BirthdayStageData.Frame frame,long now){
        float[] shot=frame.camera;
        float ex=shot[0],ey=shot[1],ez=shot[2],tx=shot[3],ty=shot[4],tz=shot[5];
        float dx=tx-ex,dy=ty-ey,dz=tz-ez;
        float distance=(float)Math.hypot(dx,dz);
        float shotYaw=(float)Math.atan2(dx,-dz),shotPitch=(float)Math.atan2(-dy,distance);
        float rollSin=(float)Math.sin(shot[7]),rollCos=(float)Math.cos(shot[7]);
        // Tilt along the view's right axis so the sky and the set roll together.
        Matrix.setLookAtM(view,0,ex,ey,ez,tx,ty,tz,-rollSin*(float)Math.cos(shotYaw),
                rollCos,-rollSin*(float)Math.sin(shotYaw));
        Matrix.perspectiveM(stageProjection,0,shot[6],aspect,shot[8],shot[9]);
        Matrix.multiplyMM(vp,0,stageProjection,0,view,0);frustum();
        float lens=(float)Math.tan(shot[6]*Math.PI/360.);
        boolean outside=(frame.flags&BirthdayStageData.WORLD)!=0;
        float[] cut=(frame.flags&BirthdayStageData.CUTOUT)!=0?frame.cutout:null;
        BirthdayStageData.Hero heroPose=frame.hero;
        drawBackdrop(ex,ey,ez,shotYaw,shotPitch,lens*rollCos,lens*rollSin,frame.lighting,now,outside,cut,
                heroPose.present?heroPose.base[0]:tx,heroPose.present?heroPose.base[2]:tz,
                heroPose.present?heroPose.base[3]:0f,heroPose.present?heroPose.base[1]:ty);

        stageProps.draw(vp,frame.lighting,ex,ey,ez,stageData,frame,false);
        if(heroPose.present)drawAuthoredHero(heroPose,frame.lighting,ex,ey,ez,!outside);
        drawAuthoredCast(frame,frame.lighting,ex,ey,ez,!outside);
        if(live.shot==LiveCutscene.Shot.POST_CREDITS)birthdayProps.draw(this,birthday.stage(),ex,ez,frame.lighting);
        if(outside&&waterRenderer!=null){
            waterRenderer.draw(vp,water,swimPose,runner,ex,ey,ez,frame.lighting);
            waterRenderer.drawPassenger(this,npcRenderer,water,ex,ey,ez,frame.lighting);
        }
        stageProps.draw(vp,frame.lighting,ex,ey,ez,stageData,frame,true);
    }

    private void drawAuthoredCast(BirthdayStageData.Frame frame,float[] light,float ex,float ey,float ez,boolean indoors){
        for(int i=0;i<frame.npcCount;i++){
            BirthdayStageData.Npc npc=frame.npcs[i];
            npcRenderer.drawStory(this,ex,ey,ez,light,indoors,npc.model,npc.palette,npc.pose,npc.extra);
        }
        for(int i=0;i<frame.dogCount;i++){
            BirthdayStageData.Dog dog=frame.dogs[i];
            npcRenderer.storyDog().drawStory(this,dog.clip,dog.pose,ex,ey,ez,light,bodyTexture);
        }
    }

    private void drawAuthoredHero(BirthdayStageData.Hero heroPose,float[] light,float ex,float ey,float ez,
                                 boolean indoors){
        float[] place=heroPose.base;
        glUseProgram(program);
        glUniformMatrix4fv(matrix,1,false,vp,0);
        glUniform3f(eye,ex,ey,ez);
        glUniform4fv(actorDay,1,light,0);
        glUniform2f(actorWetness,0f,0f);
        glUniform2f(waterPoseLocation,0f,0f);
        glUniform1f(actorInteriorLight,indoors?1f:0f);
        glUniform1f(bikeRigUniform,0f);
        glUniform1f(shadow,0f);
        glUniform1f(actorCoverageUniform,1f);
        glUniform2f(storyScale,place[5],place[6]);
        glUniform4f(actor,place[0],place[2],place[3],place[1]);
        glUniform3f(pose,-place[4],0f,place[1]);
        glUniform4fv(skeletonLocation,8,heroPose.rig,0);
        glUniform4fv(fenceHandsUniform,2,heroPose.hands,0);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,bodyTexture);
        if(!vertexArrays){glEnableVertexAttribArray(p);glEnableVertexAttribArray(uv);glEnableVertexAttribArray(col);}
        for(Mesh mesh:hero)mesh.draw(p,uv,col);
        if(heroPose.pocket)for(Mesh mesh:seryogaPocket)mesh.draw(p,uv,col);
        if(!vertexArrays){glDisableVertexAttribArray(p);glDisableVertexAttribArray(uv);glDisableVertexAttribArray(col);}
        glUniform2f(storyScale,1f,1f);
    }

    private void drawBackdrop(float ex,float ey,float ez,float aimYaw,float aimPitch,float lensX,float lensY,
                              float[] light,long now,boolean outside,float[] cut,float x,float z,float heading,float y){
        glClearColor(.77f,.82f,.85f,1);
        glClear(GL_DEPTH_BUFFER_BIT|GL_COLOR_BUFFER_BIT);
        glDisable(GL_DEPTH_TEST);glUseProgram(sky);
        if(vertexArrays)GLES30.glBindVertexArray(skyArray);
        else{
            glBindBuffer(GL_ARRAY_BUFFER,skyBuffer);glEnableVertexAttribArray(skyPos);
            glVertexAttribPointer(skyPos,2,GL_FLOAT,false,8,0);
        }
        glUniform3f(skyAim,aimYaw,aimPitch,aspect);
        glUniform2f(skyLens,lensX,lensY);
        glUniform4fv(skyDay,1,light,0);
        glDrawArrays(GL_TRIANGLES,0,3);
        if(!vertexArrays)glDisableVertexAttribArray(skyPos);
        glEnable(GL_DEPTH_TEST);
        if(!outside)return;
        glUseProgram(streetsProgram);
        glUniform4fv(streetsDay,1,light,0);
        glUniformMatrix4fv(streetsVP,1,false,vp,0);
        glUniform3f(streetsEye,ex,ey,ez);
        glUniform4f(streetsActor,x,z,heading,y);
        glUniform1f(streetsTime,(now%128_000_000_000L)*1e-9f);
        if(cut!=null){
            glUniform3fv(stageCutOrigin,1,cut,0);
            glUniform3f(stageCutSize,cut[3]-cut[0],cut[4]-cut[1],cut[5]-cut[2]);
        }else{
            glUniform3f(stageCutOrigin,FoodCourtGlass.MASK_X,FoodCourtWindow.BOTTOM_Y,FoodCourtGlass.MASK_Z);
            glUniform3f(stageCutSize,-1f,0f,0f);
        }
        if(streetsDentContact>=0){
            boolean visibleDents=impacts.visibleDents(ex,ey,ez)>0;
            if(visibleDents||hadVisibleDents){
                glUniform4fv(streetsDentContact,ImpactEffects.DRAW_DENTS,impacts.dents,0);
                glUniform4fv(streetsDentSurface,ImpactEffects.DRAW_DENTS,impacts.surface,0);
            }
            hadVisibleDents=visibleDents;
        }
        if(!vertexArrays){glEnableVertexAttribArray(p);glEnableVertexAttribArray(uv);glEnableVertexAttribArray(col);}
        glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,shadowMap);
        for(MeshGroup group:cityGroups)group.drawVisible(p,uv,col,planes);
        for(Mesh mesh:grass){
            float gx=Math.max(0,Math.max(mesh.minX-ex,ex-mesh.maxX));
            float gz=Math.max(0,Math.max(mesh.minZ-ez,ez-mesh.maxZ));
            if(gx*gx+gz*gz<32*32&&mesh.visible(planes))mesh.draw(p,uv,col);
        }
        if(!vertexArrays){glDisableVertexAttribArray(p);glDisableVertexAttribArray(uv);glDisableVertexAttribArray(col);}
        partyWindowRenderer.draw(this,ex,ey,ez,light,now);
        motorcycleRenderer.draw(this,motorcycles,ex,ey,ez,light);
        if(roofHay.ready()){
            roofDetailsRenderer.draw(this,ex,ey,ez,light);
            haystackRenderer.draw(this,RoofHaySite.HAY_X,roofHay.hayFloor,RoofHaySite.HAY_Z,
                    ex,ey,ez,light,roofHay.leap,hayEffectAge);
        }
    }

    private float cameraFloor(float x,float z){
        float floor=world.interiorAt(x,z)||runner.y>=RoofHaySite.ROOF_Y-.20f
                ?world.floorNear(x,z,runner.y):GroundRelief.height(x,z);
        return water.cameraFloor(x,z,floor,rides.droppingIntoWater());
    }

    private boolean cameraSolid(float x,float z,float radius,float y){
        return water.cameraSolid(x,z,radius,y,rides.droppingIntoWater())||
                rides.vehicleSolidAt(x,z,radius,y)||HatShop.blocksCamera(x,z,radius,y);
    }

    private boolean placeDirectedCamera(LiveCutscene live,NpcSystem.Actor subject,float pivotX,float pivotZ,float dt){
        float blend=live.cameraWeight();
        if(blend<=0f||(live.atVlad()||live.atMark())&&subject==null)return false;
        if(live.atHatShop())HatShop.compose(live.seconds(),runner,shotPosition);
        else if(live.shot==LiveCutscene.Shot.CHALK_CIRCLE)ChalkCircle.compose(live.seconds(),runner,shotPosition);
        else if(live.atSeryoga()){
            float floor=seryogaFloor();
            live.composeSeryoga(BirthdayScenario.ASHTRAY_X,floor,BirthdayScenario.ASHTRAY_Z,
                    runner.x,runner.y,runner.z,shotPosition);
            seryogaStaging.camera(live.seconds(),floor,shotPosition);
        }else if(live.atMark())live.composeMark(subject.x,subject.y,subject.z,runner.x,runner.z,shotPosition);
        else if(live.atVlad()){
            live.composition(subject.x,subject.y,subject.z,shotPosition);
            if(live.shot==LiveCutscene.Shot.VLAD_RETURN)frameVladDeparture(live.seconds());
        }
        else live.composition(runner.x,runner.y,runner.z,shotPosition);
        live.blendView(shotPosition,blend,camera.eyeX,camera.eyeY,camera.eyeZ,
                pivotX,camera.targetY,pivotZ);
        float x=shotPosition[3],y=shotPosition[4],z=shotPosition[5];
        if(cameraSolid(x,z,ChaseCamera.RADIUS,y))return false;
        float vx=shotPosition[0]-x,vy=shotPosition[1]-y,vz=shotPosition[2]-z;
        float reach=(float)Math.sqrt(vx*vx+vy*vy+vz*vz);
        if(reach<.18f)return false;
        directedCamera.distance=reach;
        directedCamera.place(cameraObstacles,cameraSupport,x,y,z,vx/reach,vy/reach,vz/reach,reach,dt);
        return directedCamera.distance>=.18f;
    }

    private void frameVladDeparture(float time){
        NpcSystem.Actor dog=birthday.mark.actor();
        if(dog==null||birthday.mark.guest()==null||time<9.12f)return;
        float blend=Math.min(1f,(time-9.12f)/1.08f);
        blend*=blend*(3f-2f*blend);
        float s=(float)Math.sin(dog.heading),c=(float)Math.cos(dog.heading);
        shotPosition[0]+=(dog.x+3.85f*c+.58f*s-shotPosition[0])*blend;
        shotPosition[1]+=(dog.y+1.92f-shotPosition[1])*blend;
        shotPosition[2]+=(dog.z+3.85f*s-.58f*c-shotPosition[2])*blend;
        shotPosition[3]+=(dog.x-.25f*s-shotPosition[3])*blend;
        shotPosition[4]+=(dog.y+1.16f-shotPosition[4])*blend;
        shotPosition[5]+=(dog.z+.25f*c-shotPosition[5])*blend;
    }

    private void updateVladDeparture(LiveCutscene live,float dt,boolean onFoot,boolean usingControls){
        MarkEncounter mark=birthday.mark;
        if(birthday.stage().hasGrishaCompanion()){
            vladDialoguePending=vladMountPending=false;
            synchronized(rides){
                mark.updateGrishaGuest(runner,rides,water,dt,onFoot&&live==null,birthday.grishaActor());
            }
            return;
        }
        if(birthday.stage()!=BirthdayScenario.Stage.GRISHA_BALCONY){
            mark.releaseGuest();
            vladDialoguePending=vladMountPending=false;
            return;
        }
        boolean returning=live!=null&&live.shot==LiveCutscene.Shot.VLAD_RETURN;
        if(returning)vladDialoguePending=false;
        float time=returning?live.seconds():0f;
        boolean skipping=returning&&live.finishedForSave();
        if(returning&&!mark.riding()&&(time>=10.07f||skipping))vladMountPending=true;
        if(live==null&&(!onFoot||usingControls))vladMountPending=false;
        synchronized(rides){
            if((returning&&(time>=5.05f||skipping)||vladMountPending)&&onFoot){
                if((time>=7.46f||vladMountPending)&&mark.guest()==null)mark.takeGuest(vladCrowd.takeGuest());
                mark.prepareDeparture(runner,rides,water,dt);
                if(vladMountPending&&mark.guest()!=null&&mark.mount(runner,rides,water)){
                    vladMountPending=false;
                    skeleton.afterRide();
                }
            }
            boolean follow=onFoot&&live==null&&!vladDialoguePending;
            if(follow&&mark.guest()==null)mark.takeGuest(vladCrowd.takeGuest());
            mark.updateGuest(runner,rides,water,dt,follow);
        }
    }

    private void playVladVoice(LiveCutscene live,float eyeX,float eyeY,float eyeZ,float rightX,float rightZ){
        int cue=vladCrowd.takeCall();
        if(live!=null&&!live.allowsCrowd())cue=-1;
        NpcSystem.Actor source=cue>=0?vladCrowd.girl(cue):null;
        if(source==null)return;
        float dx=source.x-eyeX,dy=source.y+1.48f-eyeY,dz=source.z-eyeZ;
        float gain=.90f/(1f+(dx*dx+dy*dy+dz*dz)/64f);
        float pan=(dx*rightX+dz*rightZ)/Math.max(4f,(float)Math.hypot(dx,dz));
        audio.vladVoice(cue,gain*(1f-.65f*Math.max(0,pan)),gain*(1f-.65f*Math.max(0,-pan)));
    }

    private void prepareLiveCutscene(LiveCutscene live){
        if(live.atHatShop()){
            if(hatShopReachable())HatShop.faceVendor(runner);
            else live.requestSkip();
            return;
        }
        if(!live.atVlad()&&!live.atMark()&&!live.atSeryoga())return;
        boolean bonding=live.shot==LiveCutscene.Shot.MARK_BOND;
        BirthdayScenario.Stage place=live.atSeryoga()?BirthdayScenario.Stage.SERYOGA:live.atVlad()?BirthdayScenario.Stage.VLAD:
                bonding?BirthdayScenario.Stage.MARK_TAME:BirthdayScenario.Stage.MARK;
        double separation=Math.hypot(runner.x-place.x,runner.z-place.z);
        boolean fitsShot=separation<=(bonding?12f:6f)&&(!live.atSeryoga()||separation>=.62f);
        if(fitsShot&&rides.active==null&&!water.ownsRunner())return;
        // Recover the safe staging position after an old save or a start inside the ashtray.
        synchronized(rides){
            Runner approach=live.atVlad()?BirthdayCheckpoint.VLAD.approach(world,rides,water,null):
                    BirthdayCheckpoint.cutsceneApproach(world,rides,water,place);
            if(approach==null){live.requestSkip();return;}
            if(water.ownsRunner())water.restore(dryBirthdayCheckpoint,approach);
            if(water.ownsRunner()){live.requestSkip();return;}
            if(rides.active!=null)rides.restoreParked(rides.snapshot());
            runner=approach;
            resetBirthdayView(approach.heading,.035f,3.85f);
        }
    }

    private float seryogaFloor(){
        return world.floorNear(BirthdayScenario.ASHTRAY_X,BirthdayScenario.ASHTRAY_Z,0f);
    }

    private void updateSeryogaPasser(LiveCutscene live,float dt){
        if(live==null||!live.atSeryoga()||live.finishedForSave()){
            npcs.removeStoryActor(seryogaStaging.passerId);
            seryogaStaging.clear();
            return;
        }
        float t=live.seconds(),x=BirthdayScenario.ASHTRAY_X,z=BirthdayScenario.ASHTRAY_Z;
        seryogaStaging.sample(t,seryogaFloor());
        if(t>=10.2f){
            npcs.removeStoryActor(seryogaStaging.passerId);
            seryogaStaging.passerId=-1;
            return;
        }
        if(seryogaStaging.passerId<0)seryogaStaging.passerId=npcs.spawn(NpcSystem.Kind.STORY,
                x+SeryogaStaging.PASSER_X,z+SeryogaStaging.PASSER_Z,SeryogaStaging.PASSER_HEADING,4);
        NpcSystem.Actor actor=npcs.find(seryogaStaging.passerId);
        if(actor!=null){
            seryogaStaging.gesture(actor,live.seryogaStartled(),live.speaker()==LiveCutscene.Speaker.PASSERBY);
            if(t>=7.72f)npcs.moveStoryActor(actor,x-5.90f,z+1.14f,1.57f,dt,runner);
        }else if(t<6.01f)seryogaStaging.cigaretteVisible=false;
        float desired=(float)Math.atan2(x-runner.x,runner.z-z);
        runner.heading+=Math.IEEEremainder(desired-runner.heading,2*Math.PI)*Math.min(1f,dt*4.2f);
    }

    private void poseSeryoga(float transfer){
        float x=BirthdayScenario.ASHTRAY_X+SeryogaStaging.SEAT_X;
        float z=BirthdayScenario.ASHTRAY_Z+SeryogaStaging.SEAT_Z;
        float y=seryogaFloor()+BirthdayScenario.ASHTRAY_BOWL;
        float startHeading=SeryogaStaging.SEAT_HEADING;
        float c=(float)Math.cos(runner.heading),s=(float)Math.sin(runner.heading);
        float pocketX=runner.x-.13f*c+.19f*s,pocketZ=runner.z-.13f*s-.19f*c;
        seryogaPose[0]=x+(pocketX-x)*transfer;
        seryogaPose[1]=y+(runner.y+1.10f-y)*transfer+.29f*(float)Math.sin(Math.PI*transfer);
        seryogaPose[2]=z+(pocketZ-z)*transfer;
        seryogaPose[3]=startHeading+transfer*(float)Math.IEEEremainder(runner.heading-startHeading,2*Math.PI);
    }

    private void drawSeryoga(LiveCutscene live,float eyeX,float eyeY,float eyeZ,float idleTime){
        float transfer=live==null?0f:live.seryogaTransfer();
        if(transfer>=1f)return;
        npcRenderer.drawSeryoga(this,eyeX,eyeY,eyeZ,lighting,
                seryogaPose[0],seryogaPose[1],seryogaPose[2],seryogaPose[3],1f-transfer,
                live!=null&&live.speaker()==LiveCutscene.Speaker.SERYOGA?1f:0f,
                live==null?0f:live.seryogaStartled(),live==null?idleTime:live.seconds(),live==null?0f:live.seryogaToast());
    }

    private void hitFromRival(int amount,float x,float z){
        if(melee.blocks(runner,x,z)||!vitals.damage(amount))return;
        runner.compression=Math.max(runner.compression,.24f);
        if(!vitals.alive()){
            cancelFight();
            runner.collapseAwayFrom(x,z);
        }
    }

    private void respawnAtStart(){
        clearEasterEncounters();
        birthday.mark.stopRiding();
        runner=new Runner(world);
        yaw=world.spawnYaw;pitch=.035f;
        cameraY=runner.y+1.10f;
        leadX=leadZ=lookHold=0f;
        skeleton.afterRide();
        rideNotice=null;noticeTime=0;
        vitals.respawn();
    }

    boolean jumpToBirthdayCheckpoint(BirthdayCheckpoint checkpoint){
        synchronized(rides){
            int before=birthday.saveState();
            birthday.restoreState(checkpoint.stage.saveCode);
            boolean opening=checkpoint==BirthdayCheckpoint.OPENING;
            Runner target=opening?new Runner(world):checkpoint.approach(world,rides,water,birthday);
            if(target==null){
                birthday.restoreState(before);
                return false;
            }
            if(opening)birthday.queueArrival();
            if(checkpoint.directorEnding!=null){
                birthday.setDirectorEnding(checkpoint.directorEnding);
                if(!birthday.interact(target,true)){
                    birthday.restoreState(before);
                    return false;
                }
            }
            if(water.ownsRunner())water.restore(dryBirthdayCheckpoint,target);
            if(water.ownsRunner()){
                birthday.restoreState(before);
                return false;
            }
            if(rides.active!=null)rides.restoreParked(rides.snapshot());
            clearEasterEncounters();
            abandonGrishaHall();
            vladDialoguePending=vladMountPending=false;
            runner=target;
            vitals.respawn();
            resetBirthdayView(target.heading,.035f,3.85f);
            return true;
        }
    }

    boolean jumpToEasterEggCheckpoint(EasterEggCheckpoint checkpoint){
        synchronized(rides){
            Runner target=checkpoint.approach(world,rides,water);
            if(target==null)return false;
            if(checkpoint==EasterEggCheckpoint.BOAT||water.ownsRunner())water.restore(dryBirthdayCheckpoint,target);
            if(water.ownsRunner())return false;
            if(rides.active!=null)rides.restoreParked(rides.snapshot());
            birthday.restoreState(BirthdayScenario.Stage.VLAD.saveCode);
            clearEasterEncounters();
            water.pollBoatDialogueCompleted();
            abandonGrishaHall();
            vladDialoguePending=vladMountPending=false;
            runner=target;
            vitals.respawn();
            waitForClinicPreviewStep=checkpoint==EasterEggCheckpoint.CLINIC;
            if(checkpoint==EasterEggCheckpoint.PLAZA_WEB)restoreTraversalProgress(0);
            resetBirthdayView(target.heading,.035f,3.85f);
            return true;
        }
    }

    boolean jumpToTraversalCheckpoint(TraversalCheckpoint checkpoint){
        synchronized(rides){
            float floor=world.floorNear(checkpoint.x,checkpoint.z,checkpoint.y);
            if(!Float.isFinite(floor)||Math.abs(floor-checkpoint.y)>.18f
                    ||!world.walkable(checkpoint.x,checkpoint.z,floor)
                    ||rides.overlapsParked(checkpoint.x,checkpoint.z,Runner.RADIUS))return false;
            Runner target=new Runner(world);
            target.x=checkpoint.x;target.y=floor;target.z=checkpoint.z;target.heading=checkpoint.heading;
            if(water.ownsRunner())water.restore(dryBirthdayCheckpoint,target);
            if(water.ownsRunner())return false;
            if(rides.active!=null)rides.restoreParked(rides.snapshot());
            boolean atGlass=checkpoint==TraversalCheckpoint.FOOD_COURT||checkpoint==TraversalCheckpoint.FOOD_COURT_MARK;
            birthday.restoreState(checkpoint==TraversalCheckpoint.FOOD_COURT_MARK
                    ?BirthdayScenario.Stage.SERYOGA.saveCode:BirthdayScenario.Stage.VLAD.saveCode);
            clearEasterEncounters();
            abandonGrishaHall();
            vladDialoguePending=vladMountPending=false;
            if(atGlass)restoreTraversalProgress(0);
            else if(checkpoint==TraversalCheckpoint.WEB_PROMENADE)
                restoreTraversalProgress(traversalProgress()|FoodCourtGlass.WEB_LEARNED);
            if(checkpoint==TraversalCheckpoint.FOOD_COURT_MARK){
                birthday.mark.stageForHandoff(-56.7f,target.z,target.heading);
                NpcSystem.Actor dog=birthday.mark.actor();
                if(dog==null)return false;
                dog.x=target.x;dog.z=target.z;dog.y=floor;
                if(!birthday.mark.mount(target,rides,water))return false;
            }
            runner=target;
            vitals.respawn();
            resetBirthdayView(target.heading,.08f,3.85f);
            return true;
        }
    }

    private void prepareGrishaLanding(BirthdayStageData.Frame last){
        synchronized(rides){
            BirthdayScenario.Stage place=BirthdayScenario.Stage.GRISHA_BALCONY;
            float support=world.floorNear(place.x,place.z,place.y);
            if(birthday.stage()==BirthdayScenario.Stage.DENIS_ROUTE&&rides.active==null&&!water.ownsRunner()
                    &&Float.isFinite(support)&&world.walkable(place.x,place.z,support)
                    &&!rides.overlapsVehicles(place.x,place.z,.30f,support)){
                Runner landed=new Runner(world);
                landed.x=place.x;landed.y=support;landed.z=place.z;
                landed.heading=BirthdayScenario.DENIS_LANDING_HEADING;
                runner=landed;
                if(last.dogCount>0){
                    float[] dogPose=last.dogs[0].pose;
                    birthday.mark.stageForHandoff(dogPose[0],dogPose[2],dogPose[3]);
                }
                day.setHour(BirthdayScenario.GRISHA_VIEW_HOUR);
                resetBirthdayView(BirthdayScenario.GRISHA_VIEW_YAW,BirthdayScenario.GRISHA_VIEW_PITCH,
                        BirthdayScenario.GRISHA_VIEW_DISTANCE);
            }
        }
    }

    private boolean placeCanalPourStance(){
        float x=BirthdayScenario.CANAL_POUR_X,z=BirthdayScenario.CANAL_POUR_Z;
        float y=world.floorNear(x,z,0f);
        if(!Float.isFinite(y)||Math.abs(y)>.15f||!world.walkable(x,z,y)
                ||rides.active!=null||birthday.mark.riding()||water.ownsRunner()
                ||rides.overlapsVehicles(x,z,NpcSystem.RADIUS,y))return false;
        Runner standing=new Runner(world);
        standing.x=x;standing.y=y;standing.z=z;
        standing.heading=BirthdayScenario.CANAL_POUR_YAW;
        runner=standing;
        skeleton.afterRide();
        return true;
    }

    void restoreBirthdayPosition(float x,float y,float z,float viewYaw,float heading,float viewPitch,
                                 float distance,float[] savedRides,float[] savedWater){
        synchronized(rides){
            Runner target=new Runner(world);
            float supported=world.floorNear(x,z,y);
            if(!Float.isInfinite(supported)&&!Float.isNaN(supported)&&world.walkable(x,z,supported)){
                target.x=x;
                target.y=supported;
                target.z=z;
            }
            target.heading=heading;
            if(water.restore(savedWater,target))rides.restoreParked(savedRides);
            else rides.restore(savedRides,target);
            clearEasterEncounters();
            abandonGrishaHall();
            vladDialoguePending=vladMountPending=false;
            runner=target;
            if(!vitals.alive())runner.collapseAwayFrom(runner.x,runner.z);
            resetBirthdayView(viewYaw,viewPitch,distance);
        }
    }

    private void resetBirthdayView(float viewYaw,float viewPitch,float distance){
        resetBirthdayView(viewYaw,viewPitch,distance,false);
    }

    private void resetBirthdayView(float viewYaw,float viewPitch,float distance,boolean keepOuting){
        if(!keepOuting)outings.reset();
        mobility.reset();
        release();
        web.release();webAvailable=false;lastWebHeld=false;markWebAssist=0f;
        roofHay.reset();hayEffectAge=-1f;webCameraBlend=webGripBlend=0f;
        cancelFight();
        respawnRequested=paintAction=false;
        couriers.progress.cancelPaint();
        changeRide(rides.active);
        markRiding=birthday.mark.riding();
        yaw=hudYaw=viewYaw;
        pitch=viewPitch;
        desiredDistance=distance;
        camera.distance=distance;
        impacts.resetCamera();
        cameraY=runner.y+1.10f;
        leadX=leadZ=lookHold=turnWeight=driveWeight=0f;
        skeleton.afterRide();
        hudX=runner.x;
        hudZ=runner.z;
        hudHeading=runner.heading;
        inWater=water.ownsRunner();
        paddling=water.riding();
        rideNotice=null;
        noticeTime=0f;
        actionLabel=interactionLabel(rides.active,rides.active==null?rides.nearby(runner):null);
    }

    private boolean canAttack(){
        BirthdayScenario.Stage stage=birthday.stage();
        return vitals.alive()&&rides.active==null&&!birthday.mark.riding()&&!water.ownsRunner()
                &&runner.grounded&&!runner.fallen&&!runner.climb.active()&&!paintAction&&!roofHay.active()&&!outings.ownsPlayerPose()
                &&stage!=BirthdayScenario.Stage.CANAL_DOUSE&&stage!=BirthdayScenario.Stage.CANAL_POUR;
    }

    private String interactionLabel(RideSystem.Vehicle vehicle,RideSystem.Vehicle nearby){
        if(birthday.stage()==BirthdayScenario.Stage.CANAL_POUR||chalkCircle.trapped()||roofHay.active())return null;
        String mobilityAction=mobility.interactionLabel(runner);
        if(mobilityAction!=null)return mobilityAction;
        if(sideEncounterOnFoot()){
            String shared=outings.action(runner);
            if(shared!=null)return shared;
        }
        if(windowBreakAvailable())return "Выбить стекло";
        if(sideEncounterOnFoot()){
            String roofAction=roofHay.action(runner);
            if(roofAction!=null)return roofAction;
        }
        if(hatShopReachable())return HatShop.ACTION;
        if(sideEncounterOnFoot()){
            if(CanalFisherman.inReach(runner))return CanalFisherman.ACTION;
            String elephantAction=elephant.action(runner);
            if(elephantAction!=null)return elephantAction;
        }
        if(birthday.stage().phoneAction())return birthday.action(runner,vitals.alive());
        if(runner.climb.active())return null;
        if(vehicle!=null)return "Выйти";
        if(birthday.mark.riding()){
            String pocketRoute=birthday.mountedPocketRouteAction(runner,vitals.alive());
            if(pocketRoute!=null)return pocketRoute;
            return balconyFromMark()?birthday.stage().action:MarkEncounter.DISMOUNT;
        }
        String waterAction=water.interactionLabel(runner);
        if(waterAction!=null)return waterAction;
        if(water.ownsRunner())return null;
        String storyAction=birthday.action(runner,vitals.alive());
        if(storyAction!=null)return storyAction;
        if(territoryMode&&couriers.canPickUp(runner))return "Взять краску";
        if(territoryMode&&couriers.paintingAt(runner)>=0)return "Красить";
        if(inventory.canPickUp(runner.x,runner.y,runner.z))return "Подобрать";
        if(nearby!=null)return nearby.kind==RideSystem.Kind.MOTORCYCLE?"Сесть на мотоцикл":nearby.kind.label;
        if(canMountMark())return MarkEncounter.MOUNT;
        return canAskSeryoga()?ASK_SERYOGA:null;
    }

    private boolean canMountMark(){
        return vitals.alive()&&birthday.hasTamedMark()&&birthday.mark.canMount(runner);
    }

    private boolean canAskSeryoga(){
        return vitals.alive()&&runner.grounded&&!runner.fallen&&birthday.stage().hasPocketDestination();
    }

    boolean mountedPocketHintAvailable(){
        return markRiding&&vitals.alive()&&birthday.stage().hasPocketDestination();
    }

    void askMountedPocketHint(){
        LiveCutscene live=liveCutscene;
        if(live==null||live.inGameplay())showPocketHint(birthday.mountedPocketHint(runner,yaw,vitals.alive()));
    }

    private void showPocketHint(String hint){
        if(hint!=null){rideNotice=hint;noticeTime=4f;}
    }

    private boolean balconyFromMark(){
        return birthday.stage()==BirthdayScenario.Stage.GRISHA_BALCONY&&runner.speed<=.62f
                &&birthday.action(runner,vitals.alive())!=null;
    }

    private boolean sideEncounterOnFoot(){
        return vitals.alive()&&rides.active==null&&!birthday.mark.riding()&&!water.ownsRunner();
    }

    private boolean hatShopReachable(){
        return sideEncounterOnFoot()&&HatShop.inReach(runner);
    }

    private boolean windowBreakAvailable(){
        return sideEncounterOnFoot()&&runner.grounded&&!runner.fallen&&!runner.climb.active()
                &&windowAhead(0f,0f,false,false)!=null;
    }

    private FoodCourtWindow windowAhead(float dx,float dz,boolean aim,boolean broken){
        return world.foodCourtGlass.findPane(runner.x,runner.y,runner.z,dx,dz,aim,broken);
    }

    private void jumpTowardWindow(float dx,float dz,float viewX,float viewZ){
        if(Math.abs(dx)+Math.abs(dz)<.08f){
            FoodCourtWindow pane=windowAhead(viewX,viewZ,true,true);
            if(pane==null)pane=windowAhead(viewX,viewZ,true,false);
            if(pane!=null){dx=pane.normalX(runner.x);dz=pane.normalZ(runner.x);}
        }
        if(birthday.mark.riding())runner.jumpMounted(dx,dz);
        else runner.jump(dx,dz);
    }

    private boolean breakFoodCourtPane(FoodCourtWindow pane){
        if(pane==null||!pane.breakPane())return false;
        rideNotice="Прыгни через окно";noticeTime=4f;
        return true;
    }

    private boolean streetPunch(Runner hero,float reach,int damage){
        float dx=(float)Math.sin(hero.heading),dz=-(float)Math.cos(hero.heading);
        FoodCourtWindow pane=world.foodCourtGlass.findPane(hero.x,hero.y,hero.z,dx,dz,true,false);
        if(pane!=null&&Float.isFinite(pane.aimX(hero.x,hero.z,dx,dz,reach))&&breakFoodCourtPane(pane))return true;
        return npcs.punchRival(hero,reach,damage);
    }

    private boolean canSwingNow(){
        if(!vitals.alive()||rides.active!=null||water.ownsRunner()||runner.fallen||runner.climb.active()
                ||roofHay.active()||chalkCircle.trapped())return false;
        MarkEncounter mark=birthday.mark;
        return !mark.riding()||!runner.grounded&&mark.guest()==null;
    }

    private void stepWithMark(float dx,float dz,float sx,float sy,float dt){
        MarkEncounter mark=birthday.mark;
        if(!mark.carryingOnWeb()&&!runner.foodCourtDeparture){
            mark.stepRiding(runner,rides,water,dx,dz,dt);
            return;
        }
        if(mark.carryingOnWeb()){
            web.steer(runner,dx,dz,dt);
            runner.stepOnFoot(dx,dz,sx,sy,dt);
            web.finishStep(runner,dt);
            if(runner.grounded)mark.finishWebCarry(runner);
            mark.syncMountedActor(runner,dt);
        }else{
            runner.stepMounted(dx,dz,dt);
            mark.syncMountedActor(runner,dt);
        }
        if(runner.y<=water.level()+.35f&&water.step(runner,dx,dz,dt)){
            mark.stopRiding();
            mark.releaseGuest();
            web.release();
            skeleton.afterRide();
        }
    }

    private void updateWebGrip(float[] rig,boolean onFoot,float dt){
        if(!onFoot){webGripBlend=0f;return;}
        boolean attached=web.attached();
        if(attached){
            float cosine=(float)Math.cos(runner.heading),sine=(float)Math.sin(runner.heading);
            float lineX=web.anchorX-runner.x,lineZ=web.anchorZ-runner.z;
            float shoulderX=rig[8]-.18f,shoulderY=rig[9]+rig[30]+1.465f,shoulderZ=rig[10];
            float dx=cosine*lineX+sine*lineZ-shoulderX,dy=web.anchorY-runner.y-shoulderY;
            float dz=-sine*lineX+cosine*lineZ-shoulderZ;
            float reach=.57f/Math.max(.57f,(float)Math.sqrt(dx*dx+dy*dy+dz*dz));
            float follow=webGripBlend<.001f?1f:(float)-Math.expm1(-18f*dt);
            webGripX+=(shoulderX+reach*dx-webGripX)*follow;
            webGripY+=(shoulderY+reach*dy-webGripY)*follow;
            webGripZ+=(shoulderZ+reach*dz-webGripZ)*follow;
        }
        webGripBlend+=((attached?1f:0f)-webGripBlend)*(float)-Math.expm1(-13f*dt);
        if(webGripBlend<.001f)return;
        float[] hands=fencePose.hands;
        hands[4]=webGripX;hands[5]=webGripY;hands[6]=webGripZ;hands[7]=webGripBlend;
    }

    private void drawWeb(float[] rig,boolean carrying,float actorY,float eyeX,float eyeY,float eyeZ){
        float hx=runner.x,hy=runner.y+WebSwing.HAND_HEIGHT,hz=runner.z,length=web.length;
        if(carrying||webGripBlend>.001f){
            float c=(float)Math.cos(runner.heading),s=(float)Math.sin(runner.heading);
            float handX=rig[20],handY=rig[21],handZ=rig[22];
            if(!carrying){
                swimPose.paddleGrips(webRestPalms);
                handX=webRestPalms[3]+(webGripX-webRestPalms[3])*webGripBlend;
                handY=webRestPalms[4]+(webGripY-webRestPalms[4])*webGripBlend;
                handZ=webRestPalms[5]+(webGripZ-webRestPalms[5])*webGripBlend;
            }
            hx+=c*handX-s*handZ;hy=actorY+handY;hz+=s*handX+c*handZ;
            float vertical=web.anchorY-runner.y-WebSwing.HAND_HEIGHT;
            float physics=(float)Math.hypot(Math.hypot(web.anchorX-runner.x,web.anchorZ-runner.z),vertical);
            float visual=(float)Math.hypot(Math.hypot(web.anchorX-hx,web.anchorZ-hz),web.anchorY-hy);
            length=visual+Math.max(0f,length-physics);
        }
        webRenderer.draw(this,hx,hy,hz,web.anchorX,web.anchorY,web.anchorZ,length,eyeX,eyeY,eyeZ);
    }

    private void beginHayLeap(){
        if(!outings.startRoofLeap()){
            rideNotice="Подожди, пока напарник подойдёт к краю";
            noticeTime=1.5f;
            return;
        }
        cancelFight();
        web.release();
        roofHay.begin(runner);
        rideNotice=null;noticeTime=0f;
        hayEffectAge=-1f;
        skeleton.afterRide();
    }

    private boolean interactWithRoof(){
        if(!sideEncounterOnFoot())return false;
        String action=roofHay.action(runner);
        if(action==null)return false;
        if(RoofHaySite.LEAP.equals(action)){
            beginHayLeap();
            return true;
        }
        boolean upstairs=RoofHaySite.UP.equals(action);
        if(upstairs&&!outings.canTakeRoofAccess()){
            rideNotice="Подожди напарника у подъезда";
            noticeTime=1.5f;
            return true;
        }
        Runner target=new Runner(world);
        target.x=upstairs?RoofHaySite.ROOF_X:RoofHaySite.ENTRY_X;
        target.z=upstairs?RoofHaySite.ROOF_Z:RoofHaySite.DOOR_Z;
        target.y=world.floorNear(target.x,target.z,upstairs?RoofHaySite.ROOF_Y:roofHay.hayFloor);
        target.heading=(float)(-Math.PI*.5);
        if(!world.walkable(target.x,target.z,target.y)||rides.overlapsVehicles(target.x,target.z,.30f,target.y)){
            rideNotice="Проход занят";noticeTime=1.6f;
            return true;
        }
        runner=target;
        resetBirthdayView(target.heading,upstairs?.18f:.035f,3.85f,true);
        outings.useRoofAccess(target,upstairs);
        if(upstairs){rideNotice="Подойди к краю над стогом";noticeTime=4f;}
        return true;
    }

    private void interactInWorld(){
        if(chalkCircle.trapped()||roofHay.active())return;
        if(mobility.interact(runner)){
            cancelFight();
            rideNotice=null;noticeTime=0f;
            return;
        }
        if(sideEncounterOnFoot()&&outings.interact(runner)){
            cancelFight();
            return;
        }
        if(windowBreakAvailable()){
            cancelFight();
            breakFoodCourtPane(windowAhead(0f,0f,false,false));
            return;
        }
        if(interactWithRoof())return;
        if(hatShopReachable()){
            if(hatShop.request(runner,true)){cancelFight();rideNotice=null;noticeTime=0f;}
            return;
        }
        if(sideEncounterOnFoot()){
            if(fisherman.request(runner,true)){
                cancelFight();rideNotice=null;noticeTime=0f;
                return;
            }
            if(elephant.interact(runner)!=null)return;
        }
        if(birthday.stage().phoneAction()){
            birthday.interact(runner,vitals.alive());
            return;
        }
        if(birthday.mark.riding()){
            if(birthday.mountedPocketRouteAction(runner,vitals.alive())!=null&&birthday.interact(runner,vitals.alive())){
                rideNotice=null;noticeTime=0;
                return;
            }
            if(balconyFromMark()&&birthday.interact(runner,vitals.alive())){
                birthday.mark.stopRiding();
                birthday.mark.releaseGuest();
                skeleton.afterRide();
                rideNotice=null;noticeTime=0;
            }else if(birthday.mark.dismount(runner,rides,water)){
                skeleton.afterRide();
                rideNotice=null;noticeTime=0;
            }else{
                rideNotice=runner.grounded&&runner.speed<=.62f?"Для спуска нужно свободное место":"Остановись на земле";
                noticeTime=1.8f;
            }
            return;
        }
        if(rides.active==null){
            boolean onBoard=water.riding();
            if(water.interact(runner)){
                cancelFight();
                skeleton.afterRide();
                rideNotice=null;noticeTime=0;
                return;
            }
            if(onBoard){
                rideNotice="Остановитесь там, где можно сойти";noticeTime=2f;
                return;
            }
            if(water.ownsRunner())return;
            birthday.setDirectorEnding(couriers.progress.hasBirthdayTerritories());
            if(birthday.stage()==BirthdayScenario.Stage.GRISHA_HALL&&birthday.action(runner,vitals.alive())!=null){
                enterGrishaHall();
                return;
            }
            if(birthday.stage()==BirthdayScenario.Stage.CANAL_DOUSE&&birthday.action(runner,vitals.alive())!=null
                    &&!placeCanalPourStance()){
                rideNotice="Нужно свободное место у змея";noticeTime=2.4f;
                return;
            }
            boolean askingVlad=birthday.stage()==BirthdayScenario.Stage.VLAD_AGAIN;
            if(birthday.interact(runner,vitals.alive())){
                if(askingVlad)vladDialoguePending=true;
                cancelFight();
                rideNotice=null;noticeTime=0;
                return;
            }
            if(territoryMode&&couriers.pickUp(runner)){
                rideNotice="Краска найдена. Подойдите к вывеске";noticeTime=2.5f;
                return;
            }
            if(territoryMode&&couriers.paintingAt(runner)>=0){paintAction=true;cancelFight();return;}
            if(inventory.tryPickup(runner.x,runner.y,runner.z)){
                rideNotice="Приливные клинки экипированы";noticeTime=2f;
                return;
            }
        }
        boolean wasRiding=rides.active!=null;
        if(rides.interact(runner)){
            if(wasRiding){
                Runner fresh=new Runner(world);
                fresh.x=runner.x;fresh.z=runner.z;fresh.y=runner.y;fresh.heading=runner.heading;
                runner=fresh;skeleton.afterRide();
            }
            rideNotice=null;noticeTime=0;
        }else if(wasRiding){
            rideNotice=rides.active.groundSpeed()>.4f?"Сначала остановитесь":"Для выхода нужно свободное место";
            noticeTime=1.6f;
        }else if(canMountMark()){
            boolean withGrisha=birthday.stage().hasGrishaCompanion();
            if(birthday.mark.mount(runner,rides,water,withGrisha)){
                cancelFight();
                skeleton.afterRide();
                rideNotice=null;noticeTime=0;
            }else{
                rideNotice=withGrisha?"Подожди Гришу и найди место для посадки":birthday.mark.guest()!=null?
                        "Нужно свободное место для посадки вдвоём":"Здесь Марку тесно";
                noticeTime=1.8f;
            }
        }else if(canAskSeryoga()){
            showPocketHint(birthday.stage().pocketHint(runner.x,runner.z,yaw));
        }
    }
}
