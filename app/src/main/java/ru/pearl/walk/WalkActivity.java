package ru.pearl.walk;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


public final class WalkActivity extends Activity implements Choreographer.FrameCallback,DisplayManager.DisplayListener {
    private static final int VOICE_PERMISSION=41,MICROPHONE_CHECK_PERMISSION=42;
    private static final long VOICE_CHECK_NANOS=200_000_000L;
    private static final String BIRTHDAY_PROGRESS="birthdayProgress";
    private static final String EASTER_EGGS="completedEasterEggs";
    private static final String TRAVERSAL="plazaTraversal";
    private static final String BIRTHDAY_CUTSCENE="birthdayFilm", CUTSCENE_POSITION="birthdayFilmPosition";
    private static final String LIVE_TIMELINE="birthdayTimelineRevision", LEGACY_TIMELINE="birthdayLiveTimeline";
    private static final String LIVE_POSE_CLIP="birthdayLivePose", MARK_CHASE="birthdayMarkChase";
    private static final String SERYOGA_NOTE_POSE="mark_note", SERYOGA_NOTE_TITLE="Записка от Серёги";
    private static final String[] LIVE_POSE_FIELDS={"x","y","z","yaw","heading","pitch","cameraDistance"};
    private GLSurfaceView surface;
    private NpcVoiceInput voiceInput;
    private NpcSpokenOutput npcOutput;
    private NpcEncounters.Speech playingNpcSpeech;
    private boolean restartNpcSpeech,playerSpeaking;
    private boolean voiceEnabled,voiceAutomatic,voicePermissionPrompted,lastVoiceNearby,voiceTranscriptEnabled;
    private int heldVoiceListener=-1;
    private MicrophoneCheck microphoneCheck;
    private TextView voiceTranscript;
    private final Runnable expireVoiceTranscript=this::clearVoiceTranscript;
    private long nextVoiceCheck;
    private Scene scene;
    private BirthdayStageAudio birthdayAudio;
    private DenisStoryVoice denisVoice;
    private MotorcycleAmbience motorcycleAmbience;
    private GameUpdates updates;
    private TextView updateStatus;
    private HallMusic hallMusic;
    private HallDoorAudio hallDoorAudio;
    private Controls controls;
    private ImageButton settingsButton;
    private final DesktopInput.MouseDrag mouseDrag=new DesktopInput.MouseDrag();
    private AlertDialog panel;
    private String pendingCutscene;
    private int restoredCutscenePosition;
    private boolean active,hasSurface;
    private long spaceReadySince=Long.MAX_VALUE,handledSpaceTime=-1;
    private RenderProfile profile;
    private int bufferWidth,bufferHeight;
    private int savedBirthdayProgress,savedEasterEggs,savedTraversal;
    private Bundle ordinaryRun;
    private boolean checkpointBusy;
    private int displayId=-1,hintedFps=-1;
    private Runnable stopThermal;
    private final FrameClock frameClock=new FrameClock();
    private DisplayManager displayManager;
    private final ExecutorService keyWork=Executors.newSingleThreadExecutor();
    private void immersive(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);immersive();
        displayManager=(DisplayManager)getSystemService(DISPLAY_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateStatus=createHudBanner(11,236,1);
        updates=new GameUpdates(this,this::openPanel,this::showUpdateStatus);
        updates.start();
        try{scene=new Scene(this,new World(this));}catch(Exception e){throw new IllegalStateException(e);}
        birthdayAudio=new BirthdayStageAudio(this);
        denisVoice=new DenisStoryVoice(this);
        motorcycleAmbience=new MotorcycleAmbience(this);
        hallMusic=new HallMusic(this);
        hallDoorAudio=new HallDoorAudio(this);
        SharedPreferences saved=getPreferences(MODE_PRIVATE);
        int completedEggs=saved.getInt(EASTER_EGGS,0);
        int traversal=saved.getInt(TRAVERSAL,0);
        scene.restoreTraversalProgress(state==null?traversal:state.getInt(TRAVERSAL,traversal));
        savedTraversal=scene.traversalProgress();
        scene.easterEggs.restore(state==null?completedEggs:state.getInt(EASTER_EGGS,completedEggs),savedTraversal);
        savedEasterEggs=completedEggs;
        int birthdayProgress=saved.getInt(BIRTHDAY_PROGRESS,0);
        scene.birthday.restoreState(state==null?birthdayProgress:state.getInt(BIRTHDAY_PROGRESS,birthdayProgress));
        savedBirthdayProgress=scene.birthday.saveState();
        String savedClip=state!=null&&state.containsKey(BIRTHDAY_CUTSCENE)
                ?state.getString(BIRTHDAY_CUTSCENE):saved.getString(BIRTHDAY_CUTSCENE,null);
        LiveCutscene.Shot optionalShot=LiveCutscene.Shot.forClip(savedClip);
        pendingCutscene=optionalShot!=null&&optionalShot.easterEgg()!=null?savedClip:scene.birthday.restorableClip(savedClip);
        restoredCutscenePosition=pendingCutscene==null?0:state==null?saved.getInt(CUTSCENE_POSITION,0)
                :state.getInt(CUTSCENE_POSITION,saved.getInt(CUTSCENE_POSITION,0));
        LiveCutscene.Shot restoredShot=LiveCutscene.Shot.forClip(pendingCutscene);
        int timelineRevision=state==null
                ?saved.getInt(LIVE_TIMELINE,saved.getBoolean(LEGACY_TIMELINE,false)?1:0)
                :state.getInt(LIVE_TIMELINE,state.getBoolean(LEGACY_TIMELINE,false)?1:0);
        restoredCutscenePosition=LiveCutscene.resumePosition(restoredShot,restoredCutscenePosition,timelineRevision);
        if(state==null&&!saved.contains(BIRTHDAY_PROGRESS))scene.birthday.queueArrival();
        scene.inventory.restoreState(state==null?saved.getInt("inventory",0):state.getInt("inventory",saved.getInt("inventory",0)));
        scene.setTerritoryMode(saved.getBoolean("territoryMode",saved.getBoolean("apocalypse",true)));
        int captured=saved.getInt("territoryProgress",0);
        scene.couriers.progress.restore(state==null?captured:state.getInt("territoryProgress",captured));
        voiceEnabled=saved.getBoolean("voiceInputEnabled",true);
        voiceAutomatic=saved.getBoolean("voiceAutomatic",false);
        voiceTranscriptEnabled=saved.getBoolean("voiceTranscript",false);
        scene.voiceDetectionEnabled=true;
        float savedHour=saved.getFloat("dayHour",DayCycle.DEFAULT_HOUR);
        scene.day.setHour(state==null?savedHour:state.getFloat("dayHour",savedHour));
        int savedHealth=saved.getInt("health",HeroVitals.MAX_HEALTH);
        scene.vitals.restore(state==null?savedHealth:state.getInt("health",savedHealth));
        Bundle pose=state==null?readLivePose(saved):state;
        if(pose!=null)restoreRunnerPose(pose);
        if(state!=null){
            scene.birthday.restoreMarkChase(state.getFloatArray(MARK_CHASE));
            if(scene.water.restore(state.getFloatArray("water"),scene.runner))
                scene.rides.restoreParked(state.getFloatArray("rides"));
            else scene.rides.restore(state.getFloatArray("rides"),scene.runner);
        }
        if(!scene.vitals.alive())scene.runner.collapseAwayFrom(scene.runner.x,scene.runner.z);
        scene.cameraY=scene.runner.y+1.10f;
        FrameLayout root=new FrameLayout(this);
        surface=new GLSurfaceView(this);surface.setEGLContextClientVersion(2);
        surface.setEGLConfigChooser(new DepthConfig());
        surface.setEGLContextFactory(new DepthConfig.ContextFactory());
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(scene);surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        ActivityManager memory=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        profile=new RenderProfile(memory.isLowRamDevice());
        profile.setDetailMode(saved.getBoolean("detailGraphics",false));
        controls=new Controls(this,scene);
        npcOutput=new NpcSpokenOutput(this);
        voiceInput=new NpcVoiceInput(this,new NpcVoiceInput.Listener(){
            @Override public void onStatus(NpcVoiceInput.Status status){
                controls.voiceStatus=status;
                if(checkingMicrophone())microphoneCheck.showStatus(status);
                if(status!=NpcVoiceInput.Status.LISTENING&&status!=NpcVoiceInput.Status.PROCESSING
                        &&(status!=NpcVoiceInput.Status.LOADING||heldVoiceListener<0)){
                    heldVoiceListener=-1;
                    scene.heldVoiceListener=-1;
                    controls.micId=-1;
                    finishPlayerSpeech();
                }
                controls.invalidate();
            }
            @Override public void onSpeechStarted(){
                if(canOpenVoice()&&hasVoicePermission())takeVoiceFloor();
            }
            @Override public void onPhrase(String text){
                if(canUseVoiceResult()&&hasVoicePermission())scene.queueVoicePhrase(text,heldVoiceListener);
            }
            @Override public void onSpeechEnded(){finishPlayerSpeech();}
            @Override public void onTranscript(String recognized,String phrase){
                if(checkingMicrophone())microphoneCheck.transcript.setText(recognized);
                else if(voiceTranscriptEnabled&&canUseVoiceResult()&&hasVoicePermission())showVoiceTranscript(recognized,phrase);
            }
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(profile.resize(r-l,b-t)){
                resetInteraction();
                applyProfile();
            }
        });
        surface.getHolder().addCallback(new SurfaceHolder.Callback(){
            @Override public void surfaceCreated(SurfaceHolder holder){
                hasSurface=true;hintedFps=-1;scene.resetPresentationTime();
                refreshDisplay();resetInteraction();applyProfile();nextFrame();
            }
            @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
            @Override public void surfaceDestroyed(SurfaceHolder holder){
                hasSurface=false;hintedFps=-1;
                birthdayAudio.stop();denisVoice.pause();motorcycleAmbience.pause();hallMusic.stop();hallDoorAudio.pause();
                stopVoice();stopNpcSpeech();resetInteraction();nextFrame();
            }
        });
        // Only the GL buffer is scaled. Input and the map use the entire window.
        root.addView(surface,-1,-1);root.addView(controls,-1,-1);
        addSettingsButton(root);
        FrameLayout.LayoutParams updatePosition=new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        updatePosition.topMargin=Math.round(3*getResources().getDisplayMetrics().density);
        root.addView(updateStatus,updatePosition);
        voiceTranscript=createHudBanner(13,420,4);
        FrameLayout.LayoutParams transcriptPosition=new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        float density=getResources().getDisplayMetrics().density;
        transcriptPosition.topMargin=Math.round(59*density);
        transcriptPosition.leftMargin=transcriptPosition.rightMargin=Math.round(14*density);
        root.addView(voiceTranscript,transcriptPosition);
        setContentView(root);
    }

    private TextView createHudBanner(int textSize,int widthDp,int lines){
        float density=getResources().getDisplayMetrics().density;
        TextView view=new TextView(this);
        view.setTextColor(0xfffff3df);
        view.setTextSize(textSize);
        view.setIncludeFontPadding(false);
        if(lines==1)view.setSingleLine(true);
        else view.setMaxLines(lines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setMaxWidth(Math.round(widthDp*density));
        int horizontal=Math.round(9*density),vertical=Math.round(2*density);
        view.setPadding(horizontal,vertical,horizontal,vertical);
        GradientDrawable background=new GradientDrawable();
        background.setColor(0xeb2d4141);
        background.setCornerRadius(6*density);
        view.setBackground(background);
        view.setVisibility(View.GONE);
        return view;
    }

    private void showUpdateStatus(String message){
        updateStatus.setText(message);
        updateStatus.setVisibility(message==null?View.GONE:View.VISIBLE);
    }

    private void addSettingsButton(FrameLayout root){
        float density=getResources().getDisplayMetrics().density;
        int target=Math.round(48*density),inset=Math.round(6*density),padding=Math.round(12*density);
        settingsButton=new ImageButton(this);
        settingsButton.setContentDescription(getString(R.string.settings_title));
        settingsButton.setImageResource(R.drawable.settings_gear);
        settingsButton.setPadding(padding,padding,padding,padding);
        GradientDrawable circle=new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0xb52a383a);
        settingsButton.setBackground(new InsetDrawable(
                new RippleDrawable(ColorStateList.valueOf(0x55fff4df),circle,null),inset));
        settingsButton.setOnClickListener(view->showSettings());
        settingsButton.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams position=new FrameLayout.LayoutParams(target,target,Gravity.TOP|Gravity.END);
        position.setMarginEnd(Math.round(7*density));
        position.topMargin=Math.round(4*density);
        root.addView(settingsButton,position);
    }

    private void updateSettingsButton(){
        settingsButton.setVisibility(scene.ready&&scene.vitals.alive()&&!inCutscene()?View.VISIBLE:View.INVISIBLE);
    }

    private boolean hasTestTools(){
        return (getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0;
    }

    private static final class MenuOption{
        final String title;
        final Runnable select;

        MenuOption(String title,Runnable select){
            this.title=title;
            this.select=select;
        }
    }

    private void showMenu(String title,List<MenuOption> entries){
        String[] labels=new String[entries.size()];
        for(int i=0;i<labels.length;i++)labels[i]=entries.get(i).title;
        openPanel(new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels,(dialog,index)->entries.get(index).select.run())
                .setPositiveButton("К игре",null).create());
    }

    private void showSettings(){
        if(!scene.ready||checkpointBusy||inCutscene()||panel!=null)return;
        List<MenuOption> entries=new ArrayList<>(Arrays.asList(
                new MenuOption("Карта района",this::showMap),
                new MenuOption("Текущее задание",this::showBirthdayChecklist),
                new MenuOption("Инвентарь",this::showInventory),
                new MenuOption("Микрофон",this::showVoiceSettings),
                new MenuOption("Графика",this::showGraphics),
                new MenuOption("Режимы игры и NPC",this::showGameSettings),
                new MenuOption("Обновления игры",updates::checkManually)));
        if(hasTestTools())entries.add(new MenuOption("Для тестирования",this::showTestTools));
        showMenu(getString(R.string.settings_title),entries);
    }

    private void showTestTools(){
        if(!hasTestTools()||!scene.ready||checkpointBusy||inCutscene())return;
        List<MenuOption> entries=new ArrayList<>(Arrays.asList(
                new MenuOption("Этапы сценария",this::showBirthdayCheckpoints),
                new MenuOption("Пасхалки",this::showEasterEggCheckpoints)));
        if(ordinaryRun!=null)entries.add(new MenuOption("Вернуться к прохождению",this::returnToBirthdayRun));
        showMenu("Для тестирования",entries);
    }

    private void showBirthdayCheckpoints(){
        BirthdayCheckpoint[] entries=BirthdayCheckpoint.values();
        TraversalCheckpoint[] traversal=TraversalCheckpoint.values();
        String[] labels=new String[entries.length+traversal.length];
        for(int i=0;i<entries.length;i++)labels[i]=entries[i].label;
        for(int i=0;i<traversal.length;i++)labels[entries.length+i]=traversal[i].label;
        showCheckpointPanel("Этапы сценария",labels,(d,index)->{
            if(index<entries.length)beginBirthdayCheckpoint(entries[index]);
            else beginCheckpoint(()->scene.jumpToTraversalCheckpoint(traversal[index-entries.length]));
        });
    }

    private void showEasterEggCheckpoints(){
        EasterEggCheckpoint[] entries=EasterEggCheckpoint.values();
        String[] labels=new String[entries.length];
        for(int i=0;i<entries.length;i++)labels[i]=entries[i].label;
        showCheckpointPanel("Пасхалки",labels,(d,index)->beginEasterEggCheckpoint(entries[index]));
    }

    private void showCheckpointPanel(String title,String[] labels,android.content.DialogInterface.OnClickListener click){
        if(!hasTestTools()||!scene.ready||checkpointBusy||inCutscene())return;
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels,click).setNegativeButton("Закрыть",null);
        if(ordinaryRun!=null)dialog.setNeutralButton("Вернуться к прохождению",(d,id)->returnToBirthdayRun());
        openPanel(dialog.create());
    }

    private interface CheckpointPlacement{boolean place();}

    private void beginBirthdayCheckpoint(BirthdayCheckpoint checkpoint){
        beginCheckpoint(()->scene.jumpToBirthdayCheckpoint(checkpoint));
    }

    private void beginEasterEggCheckpoint(EasterEggCheckpoint checkpoint){
        beginCheckpoint(()->scene.jumpToEasterEggCheckpoint(checkpoint));
    }

    private void beginCheckpoint(CheckpointPlacement destination){
        if(checkpointBusy||inCutscene())return;
        checkpointBusy=true;
        resetInteraction();nextFrame();
        boolean first=ordinaryRun==null;
        if(first){
            ordinaryRun=new Bundle();
            saveRun(ordinaryRun);
            persistRun(ordinaryRun);
        }
        surface.queueEvent(()->{
            boolean placed=destination.place();
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(placed){pendingCutscene=null;restoredCutscenePosition=0;}
                else{
                    if(first)ordinaryRun=null;
                    Toast.makeText(this,"У цели сейчас нет свободного подхода",Toast.LENGTH_SHORT).show();
                }
                resumeAfterCheckpoint();
            });
        });
    }

    private void returnToBirthdayRun(){
        if(ordinaryRun==null||checkpointBusy||inCutscene())return;
        checkpointBusy=true;
        resetInteraction();nextFrame();
        Bundle saved=ordinaryRun;
        surface.queueEvent(()->{
            scene.birthday.restoreState(saved.getInt(BIRTHDAY_PROGRESS));
            scene.easterEggs.restore(saved.getInt(EASTER_EGGS),saved.getInt(TRAVERSAL));
            scene.restoreTraversalProgress(saved.getInt(TRAVERSAL));
            scene.birthday.restoreMarkChase(saved.getFloatArray(MARK_CHASE));
            scene.inventory.restoreState(saved.getInt("inventory"));
            scene.vitals.restore(saved.getInt("health",HeroVitals.MAX_HEALTH));
            scene.couriers.progress.restore(saved.getInt("territoryProgress"));
            scene.setTerritoryMode(saved.getBoolean("territoryMode",true));
            scene.day.setHour(saved.getFloat("dayHour",DayCycle.DEFAULT_HOUR));
            scene.restoreBirthdayPosition(saved.getFloat("x"),saved.getFloat("y"),saved.getFloat("z"),
                    saved.getFloat("yaw"),saved.getFloat("heading"),saved.getFloat("pitch",.035f),
                    saved.getFloat("cameraDistance",3.85f),saved.getFloatArray("rides"),saved.getFloatArray("water"));
            runOnUiThread(()->{
                if(isDestroyed())return;
                pendingCutscene=saved.getString(BIRTHDAY_CUTSCENE);
                restoredCutscenePosition=saved.getInt(CUTSCENE_POSITION);
                savedBirthdayProgress=saved.getInt(BIRTHDAY_PROGRESS);
                savedEasterEggs=scene.easterEggs.mask();
                savedTraversal=saved.getInt(TRAVERSAL);
                ordinaryRun=null;
                resumeAfterCheckpoint();
            });
        });
    }

    private void resumeAfterCheckpoint(){
        checkpointBusy=false;
        denisVoice.stop();
        nextVoiceCheck=0;
        resetInteraction();applyProfile();nextFrame();immersive();
    }

    private void resetInteraction(){
        mouseDrag.reset();
        controls.reset();frameClock.reset();profile.resetSamples();
    }
    private void applyProfile(){
        int width=profile.bufferWidth(),height=profile.bufferHeight();
        if(width>0&&height>0&&(width!=bufferWidth||height!=bufferHeight)){
            bufferWidth=width;bufferHeight=height;
            surface.getHolder().setFixedSize(width,height);
        }
        int fps=active&&panel==null&&!checkpointBusy?profile.targetFps():0;
        if(Build.VERSION.SDK_INT>=30&&hasSurface&&hintedFps!=fps){
            Surface window=surface.getHolder().getSurface();
            if(window.isValid()){
                window.setFrameRate(fps,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                hintedFps=fps;
            }
        }
    }
    private void nextFrame(){
        Choreographer choreographer=Choreographer.getInstance();
        // Resume and dialog dismissal can both request the next callback.
        // Keep exactly one pending callback; GLSurfaceView coalesces draws while busy.
        choreographer.removeFrameCallback(this);
        if(active&&hasSurface&&panel==null&&!checkpointBusy){
            spaceReadySince=SystemClock.uptimeMillis();
            choreographer.postFrameCallback(this);
        }
    }
    private void openPanel(AlertDialog dialog){
        openPanel(dialog,null);
    }
    private void openPanel(AlertDialog dialog,Runnable afterDismiss){
        panel=dialog;
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=KeyEvent.KEYCODE_ESCAPE)return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)d.dismiss();
            return true;
        });
        birthdayAudio.stop();denisVoice.pause();motorcycleAmbience.pause();hallMusic.stop();hallDoorAudio.pause();
        stopVoice();stopNpcSpeech();resetInteraction();applyProfile();nextFrame();
        dialog.setOnDismissListener(d->{
            if(panel!=dialog)return;
            panel=null;
            if(afterDismiss!=null&&!isFinishing()&&!isDestroyed())afterDismiss.run();
            scene.resetPresentationTime();
            nextVoiceCheck=0;
            resetInteraction();applyProfile();nextFrame();
            immersive();
        });
        dialog.show();
    }
    private void sources(){
        float[] ring=scene.world.boundary;
        double twiceArea=0;
        for(int i=0,j=ring.length-2;i<ring.length;j=i,i+=2)
            twiceArea+=(double)ring[j]*ring[i+1]-(double)ring[i]*ring[j+1];
        String area=String.format(new Locale("ru","RU"),"%.3f км²",Math.abs(twiceArea)/2_000_000d);
        openPanel(new AlertDialog.Builder(this).setTitle("Об участке")
            .setMessage("Жемчужная Плаза, Петергофское шоссе, 51А. Площадь игрового района — "+area+".\n\nКарта © участники OpenStreetMap, ODbL 1.0.\nwww.openstreetmap.org/copyright\n\nФотографии Плазы, улиц Катерников и Адмирала Трибуца и делового центра © Алексей Фёдоров, 2014. Балконы у Матисова канала © ВикторияКириллова, 2016. Фотографии с Wikimedia Commons выправлены по перспективе для игровых фасадов. CC BY-SA 4.0.\ncreativecommons.org/licenses/by-sa/4.0/\n\nНебо и покрытия — Poly Haven и ambientCG, CC0. Шаги — swuing и congusbongus, CC BY 3.0. Ходьба и бег — CMU Motion Capture Database. Контроллер использует части three.js, MIT.")
            .setPositiveButton("К игре",null).create());
    }
    private void showMap(){
        View mapView=scene.map.overview(this,scene.world.boundary,scene.hudX,scene.hudZ,scene.hudHeading,
                scene.territoryMode()?scene.couriers.progress:null,scene.birthday.stage(),scene.markGoalX,scene.markGoalZ,scene.npcGuidance());
        openPanel(new AlertDialog.Builder(this).setTitle("Балтийская жемчужина · "+scene.day.clockText()).setView(mapView)
                .setNeutralButton("Источники",(dlg,id)->sources())
                .setNegativeButton("День",(dlg,id)->{
                    scene.day.setHour(DayCycle.DEFAULT_HOUR);
                    if(ordinaryRun==null)getPreferences(MODE_PRIVATE).edit().putFloat("dayHour",DayCycle.DEFAULT_HOUR).apply();
                })
                .setPositiveButton("К игре",null).create());
    }
    private void showBirthdayChecklist(){
        openPanel(new AlertDialog.Builder(this).setTitle("Собрать пацанов")
                .setMessage(scene.birthday.checklist()).setPositiveButton("К игре",null).create());
    }
    private void toggleBlades(){
        if(scene.inventory.setEquipped(!scene.inventory.isEquipped())&&ordinaryRun==null)
            getPreferences(MODE_PRIVATE).edit().putInt("inventory",scene.inventory.saveState()).apply();
    }

    private void showSeryogaNote(boolean delivered){
        float density=getResources().getDisplayMetrics().density;
        TextView paper=new TextView(this);
        paper.setText(BirthdayScenario.SERYOGA_NOTE);
        paper.setTextSize(22f);
        paper.setTypeface(Typeface.create("serif",Typeface.NORMAL));
        paper.setTextColor(0xff3b2b24);
        paper.setLineSpacing(3*density,1f);
        int padding=Math.round(22*density);
        paper.setPadding(padding,padding,padding,padding);
        GradientDrawable surface=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfffbf1d8,0xffead7a9});
        surface.setCornerRadius(4*density);
        surface.setStroke(Math.max(1,Math.round(density)),0xffbca376);
        paper.setBackground(surface);
        ScrollView page=new ScrollView(this);
        int margin=Math.round(18*density);
        page.setPadding(margin,Math.round(6*density),margin,Math.round(8*density));
        page.addView(paper,new FrameLayout.LayoutParams(-1,-2));
        AlertDialog note=new AlertDialog.Builder(this).setTitle(SERYOGA_NOTE_TITLE).setView(page)
                .setPositiveButton(delivered?"К КБ":"К игре",null).create();
        note.setCanceledOnTouchOutside(false);
        openPanel(note,delivered?()->{
            if(scene.birthday.readSeryogaNote())storeBirthdayProgress();
        }:null);
    }

    private void showInventory(){
        String item=scene.inventory.hasItem()?(scene.inventory.isEquipped()?"Рукопашный бой · убрать клинки":"Приливные клинки · экипировать")
                :"Пусто · клинки в центральной галерее";
        List<MenuOption> entries=new ArrayList<>();
        entries.add(new MenuOption(item,this::toggleBlades));
        if(scene.birthday.hasTamedMark())entries.add(new MenuOption(SERYOGA_NOTE_TITLE,()->showSeryogaNote(false)));
        showMenu(Runner.PLAYER_NAME+" · инвентарь",entries);
    }

    private void showGameSettings(){
        String mode=scene.territoryMode()?"Захват территорий · включён":"Захват территорий · выключен";
        boolean online=getPreferences(MODE_PRIVATE).getBoolean("npcAgentSpeech",false);
        showMenu("Режимы игры и NPC",Arrays.asList(
                new MenuOption(mode,this::toggleTerritoryMode),
                new MenuOption(online?"DeepSeek · подключён":"DeepSeek · настройки",this::showNpcSettings)));
    }

    private void toggleTerritoryMode(){
        scene.setTerritoryMode(!scene.territoryMode());
        if(ordinaryRun==null)getPreferences(MODE_PRIVATE).edit().putBoolean("territoryMode",scene.territoryMode()).apply();
    }

    private void showGraphics(){
        String fps=profile.measuredFps()>0f
                ?String.format(new Locale("ru","RU"),"%.1f",profile.measuredFps()):"—";
        String stats=String.format(Locale.ROOT,
                "%s\n3D-буфер %d×%d · экран %d×%d\nРендер %s кадров/с · цель %d\n%s\n%s\nТекстуры до %d · глубина %d бит · сглаживание %d×",
                profile.detailMode()?"Детализация":"Авто",scene.width,scene.height,
                profile.displayWidth(),profile.displayHeight(),fps,profile.targetFps(),
                scene.gpuName,scene.glVersion,scene.textureLimit,scene.depthBits,scene.samples);
        openPanel(new AlertDialog.Builder(this).setTitle("Графика")
                .setMessage(stats)
                .setPositiveButton("Детализация",(dialog,id)->setDetailGraphics(true))
                .setNegativeButton("Авто",(dialog,id)->setDetailGraphics(false))
                .setNeutralButton("К игре",null).create());
    }

    private void setDetailGraphics(boolean enabled){
        if(!profile.setDetailMode(enabled))return;
        getPreferences(MODE_PRIVATE).edit().putBoolean("detailGraphics",enabled).apply();
        applyProfile();
    }

    private void showVoiceSettings(){
        String[] choices={"Микрофон в игре","Автоматически слушать рядом с NPC","Показывать расшифровку в игре"};
        boolean[] selected={voiceEnabled,voiceAutomatic,voiceTranscriptEnabled};
        openPanel(new AlertDialog.Builder(this).setTitle("Микрофон рядом")
                .setMultiChoiceItems(choices,selected,(dialog,item,enabled)->{
                    if(item==0)setVoiceEnabled(enabled);
                    else if(item==1){
                        voiceAutomatic=enabled;
                        voicePermissionPrompted=false;
                        getPreferences(MODE_PRIVATE).edit().putBoolean("voiceAutomatic",enabled).apply();
                    }else{
                        voiceTranscriptEnabled=enabled;
                        getPreferences(MODE_PRIVATE).edit().putBoolean("voiceTranscript",enabled).apply();
                        if(!enabled)clearVoiceTranscript();
                    }
                }).setNeutralButton("Проверить микрофон",(dialog,id)->showMicrophoneCheck())
                .setPositiveButton("Готово",null).create());
    }

    private boolean checkingMicrophone(){
        return microphoneCheck!=null&&panel==microphoneCheck.dialog&&microphoneCheck.dialog.isShowing();
    }

    private void showMicrophoneCheck(){
        MicrophoneCheck check=new MicrophoneCheck(this);
        microphoneCheck=check;
        openPanel(check.dialog,()->{
            microphoneCheck=null;
            stopVoice();
        });
        check.dialog.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focused->{
            if(!checkingMicrophone()||microphoneCheck!=check)return;
            if(focused)updateMicrophoneCheck();
            else stopVoice();
        });
        if(hasVoicePermission())updateMicrophoneCheck();
        else{
            check.showStatus(NpcVoiceInput.Status.PERMISSION_REQUIRED);
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MICROPHONE_CHECK_PERMISSION);
        }
    }

    private void updateMicrophoneCheck(){
        if(checkingMicrophone()&&active&&hasVoicePermission()
                &&microphoneCheck.dialog.getWindow().getDecorView().hasWindowFocus())voiceInput.setListening(true);
    }

    private void showVoiceTranscript(String recognized,String phrase){
        String outgoing=NpcAgent.clean(phrase);
        String detail=recognized.equals(outgoing)?"":outgoing.isEmpty()?"\nРеплика не передана":
                "\nВ диалог · "+outgoing;
        voiceTranscript.setText("Распознано · "+recognized+detail);
        voiceTranscript.setVisibility(View.VISIBLE);
        voiceTranscript.removeCallbacks(expireVoiceTranscript);
        voiceTranscript.postDelayed(expireVoiceTranscript,9500L);
    }

    private void clearVoiceTranscript(){
        if(voiceTranscript==null)return;
        voiceTranscript.removeCallbacks(expireVoiceTranscript);
        voiceTranscript.setText(null);
        voiceTranscript.setVisibility(View.GONE);
    }

    private void setVoiceEnabled(boolean enabled){
        voiceEnabled=enabled;
        voicePermissionPrompted=false;
        nextVoiceCheck=0;
        getPreferences(MODE_PRIVATE).edit().putBoolean("voiceInputEnabled",enabled).apply();
        if(!enabled)stopVoice();
    }

    private boolean canPlayNpcSpeech(){
        return active&&hasSurface&&panel==null&&!inCutscene()&&hasWindowFocus()&&scene.ready&&scene.vitals.alive();
    }

    private boolean canTalkToNpc(){return canPlayNpcSpeech()&&scene.voiceNearby;}

    private boolean canOpenVoice(){
        return voiceEnabled&&canTalkToNpc();
    }

    private boolean canUseVoiceResult(){
        return voiceAutomatic?canOpenVoice():voiceEnabled&&heldVoiceListener>=0&&canPlayNpcSpeech();
    }

    private boolean showsHoldMicrophone(){return voiceEnabled&&!voiceAutomatic;}

    private boolean beginHeldVoice(){
        if(!showsHoldMicrophone()||!canTalkToNpc()||heldVoiceListener>=0||scene.voiceListenerId<0)return false;
        if(!hasVoicePermission()){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},VOICE_PERMISSION);
            return false;
        }
        heldVoiceListener=scene.voiceListenerId;
        scene.heldVoiceListener=heldVoiceListener;
        clearVoiceTranscript();
        takeVoiceFloor();
        motorcycleAmbience.pause();
        if(voiceInput.startHold())return true;
        cancelHeldVoice();
        return false;
    }

    private void endHeldVoice(){
        if(canUseVoiceResult())voiceInput.finishHold();
        else cancelHeldVoice();
    }

    private void cancelHeldVoice(){
        if(heldVoiceListener>=0)stopVoice();
    }

    private void showNpcMessage(){
        if(!canTalkToNpc())return;
        takeVoiceFloor();
        EditText input=new EditText(this);
        input.setHint(Runner.PLAYER_NAME);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(240)});
        input.setSaveEnabled(false);
        String[] message={null};
        int listenerId=scene.voiceListenerId;
        String listener=scene.voiceListener;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(listener==null?"Поговорить с прохожим":"Разговор · "+listener)
                .setView(input)
                .setPositiveButton("Сказать",(d,id)->message[0]=input.getText().toString().trim())
                .setNegativeButton("К игре",null).create();
        openPanel(dialog,()->{
            // Submit after the panel's input reset.
            if(message[0]!=null&&!message[0].isEmpty())controls.post(()->scene.queueVoicePhrase(message[0],listenerId));
        });
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void takeVoiceFloor(){
        playerSpeaking=true;
        scene.playerVoiceSpeaking(true);
        if(playingNpcSpeech!=null)playingNpcSpeech.cancelled=true;
        npcOutput.stop();
        playingNpcSpeech=null;
        restartNpcSpeech=false;
        voiceInput.setNpcPlayback(null);
        controls.invalidate();
    }

    private void finishPlayerSpeech(){
        if(!playerSpeaking)return;
        playerSpeaking=false;
        scene.playerVoiceSpeaking(false);
    }

    private void updateNpcSpeech(boolean available){
        if(playerSpeaking||scene.voiceFloorPending())return;
        if(!available||!canPlayNpcSpeech()){
            stopNpcSpeech();
            return;
        }
        if(playingNpcSpeech!=null&&playingNpcSpeech.cancelled){
            npcOutput.stop();
            playingNpcSpeech=null;
            restartNpcSpeech=false;
        }
        if(npcOutput.isSpeaking()){
            playingNpcSpeech.reportPlayback(npcOutput.playbackProgress());
            return;
        }
        if(playingNpcSpeech!=null&&!restartNpcSpeech&&!playingNpcSpeech.playbackHandled){
            playingNpcSpeech.reportPlayback(1f);
            return;
        }
        NpcEncounters.Speech next=restartNpcSpeech?playingNpcSpeech:scene.encounters.pollSpokenReply();
        restartNpcSpeech=false;
        playingNpcSpeech=next;
        if(next==null)return;
        next.reportPlayback(-1f);
        npcOutput.play(next.line,next.actor.ordinal(),next.mood);
    }

    private void stopNpcSpeech(){
        if(npcOutput!=null&&npcOutput.isSpeaking()){
            npcOutput.stop();
            restartNpcSpeech=playingNpcSpeech!=null&&!playingNpcSpeech.cancelled;
            if(restartNpcSpeech)playingNpcSpeech.reportPlayback(-1f);
        }
    }

    private NpcEncounters.Speech npcCaption(){
        if(playerSpeaking||scene.voiceFloorPending())return null;
        if(npcOutput.isSpeaking()&&playingNpcSpeech!=null&&!playingNpcSpeech.cancelled)
            return npcOutput.playbackStarted()?playingNpcSpeech:null;
        if(scene.encounters.hasSpokenReply())return null;
        NpcEncounters.Speech current=scene.encounters.speech();
        return current!=null&&current.spoken?current:null;
    }

    private boolean hasVoicePermission(){
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }

    private void stopVoice(){
        clearVoiceTranscript();
        heldVoiceListener=-1;
        scene.heldVoiceListener=-1;
        if(controls!=null)controls.micId=-1;
        if(voiceInput==null)return;
        voiceInput.setListening(false);
        voiceInput.setNpcPlayback(null);
        finishPlayerSpeech();
        scene.clearVoicePhrase();
    }

    private void updateVoiceInput(){
        if(!voiceAutomatic){
            if(heldVoiceListener>=0&&(!canUseVoiceResult()||!hasVoicePermission()))cancelHeldVoice();
            return;
        }
        if(!canOpenVoice()){
            voiceInput.setListening(false);
            return;
        }
        if(hasVoicePermission()){
            voiceInput.setListening(true);
        }else{
            stopVoice();
            if(!voicePermissionPrompted){
                voicePermissionPrompted=true;
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},VOICE_PERMISSION);
            }
        }
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code==MICROPHONE_CHECK_PERMISSION){
            if(checkingMicrophone()){
                if(hasVoicePermission())updateMicrophoneCheck();
                else microphoneCheck.showStatus(NpcVoiceInput.Status.PERMISSION_REQUIRED);
            }
            return;
        }
        if(code!=VOICE_PERMISSION)return;
        if(voiceAutomatic&&(grants.length==0||grants[0]!=PackageManager.PERMISSION_GRANTED))setVoiceEnabled(false);
        nextVoiceCheck=0;
    }

    private void setNpcRemote(boolean enabled){
        getPreferences(MODE_PRIVATE).edit().putBoolean("npcAgentSpeech",enabled).apply();
        scene.encounters.setRemoteEnabled(active&&enabled,enabled);
    }

    private void showNpcSettings(){
        AlertDialog from=panel;
        keyWork.execute(()->{
            NpcKeyStore.Source source=scene.npcKeys.source();
            runOnUiThread(()->{
                if(!active||isFinishing()||isDestroyed()||panel!=null&&panel!=from)return;
                if(source==NpcKeyStore.Source.NONE){showNpcKeyEntry();return;}
                AlertDialog.Builder settings=new AlertDialog.Builder(this).setTitle("DeepSeek V4 Flash");
                if(source==NpcKeyStore.Source.PERSONAL_UNAVAILABLE){
                    openPanel(settings.setMessage("Не удалось прочитать сохранённый ключ.")
                        .setPositiveButton("Заменить ключ",(d,id)->showNpcKeyEntry())
                        .setNegativeButton("Удалить ключ",(d,id)->deleteNpcKey())
                        .setNeutralButton("К игре",null).create());
                    return;
                }

                boolean connected=getPreferences(MODE_PRIVATE).getBoolean("npcAgentSpeech",false);
                if(source==NpcKeyStore.Source.PERSONAL){
                    settings.setMessage(connected?"Подключён через AITunnel. Игра использует личный ключ."
                            :"Личный ключ сохранён. Можно подключить DeepSeek одним нажатием.")
                        .setNeutralButton("Заменить ключ",(d,id)->showNpcKeyEntry())
                        .setNegativeButton("Удалить ключ",(d,id)->deleteNpcKey());
                }else{
                    boolean repair=source==NpcKeyStore.Source.PUBLIC_TEST_WITH_UNAVAILABLE_PERSONAL;
                    String status=connected?"Подключён общий доступ через AITunnel."
                            :"Общий доступ выключен.";
                    if(repair)status+=" Сохранённый личный ключ недоступен.";
                    settings.setMessage(status+"\n\nDeepSeek выбирает занятия ближайшим жителям и отвечает на реплики Дениса. Получает этап сюжета, вымышленное имя, занятия и историю разговора. Микрофон распознаёт речь на устройстве.")
                        .setNeutralButton(repair?"Заменить свой ключ":"Ввести свой ключ",(d,id)->showNpcKeyEntry())
                        .setNegativeButton(connected?"Отключить":"К игре",(d,id)->{if(connected)setNpcRemote(false);});
                }
                openPanel(settings.setPositiveButton(connected?"К игре":"Подключить",(d,id)->{if(!connected)setNpcRemote(true);}).create());
            });
        });
    }

    private void deleteNpcKey(){
        setNpcRemote(false);
        keyWork.execute(()->{
            boolean removed=scene.npcKeys.clear();
            runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,removed?"Ключ удалён":"Не удалось удалить ключ",Toast.LENGTH_SHORT).show();});
        });
    }

    private void showNpcKeyEntry(){
        EditText input=new EditText(this);
        input.setHint("Ключ AITunnel");
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("DeepSeek V4 Flash через AITunnel")
            .setMessage("Введите ключ один раз. При подключении DeepSeek выбирает занятия ближайшим жителям и отвечает на реплики Дениса. Получает этап сюжета, вымышленное имя, занятия и историю разговора. Микрофон распознаёт речь на устройстве.")
            .setView(input)
            .setPositiveButton("Подключить",null)
            .setNegativeButton("Закрыть",null).create();
        openPanel(dialog);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String key=input.getText().toString().trim();
            if(key.isEmpty()){input.setError("Введите ключ AITunnel");return;}
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            dialog.setCancelable(false);
            keyWork.execute(()->{
                boolean usable=scene.npcKeys.save(key);
                runOnUiThread(()->{
                    if(usable){
                        if(isDestroyed())getPreferences(MODE_PRIVATE).edit().putBoolean("npcAgentSpeech",true).apply();
                        else setNpcRemote(true);
                    }
                    if(isDestroyed()||!dialog.isShowing())return;
                    if(usable){input.getText().clear();dialog.dismiss();return;}
                    dialog.setCancelable(true);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                    input.setError("Ключ не сохранён. Проверьте формат.");
                });
            });
        });
    }

    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        if(ordinaryRun!=null)b.putAll(ordinaryRun);
        else saveRun(b);
    }

    private static String storyPoseTag(String clip,int progress){
        if(LiveCutscene.Shot.forClip(clip)!=null)return clip;
        return BirthdayScenario.savesUnreadSeryogaNote(progress)?SERYOGA_NOTE_POSE:null;
    }

    private Bundle readLivePose(SharedPreferences saved){
        String tag=storyPoseTag(pendingCutscene,scene.birthday.saveState());
        if(tag==null||!tag.equals(saved.getString(LIVE_POSE_CLIP,null)))return null;
        Bundle pose=new Bundle();
        for(String field:LIVE_POSE_FIELDS){
            float value=saved.getFloat(LIVE_POSE_CLIP+"."+field,Float.NaN);
            if(!Float.isFinite(value))return null;
            pose.putFloat(field,value);
        }
        return pose;
    }

    private void restoreRunnerPose(Bundle pose){
        float x=pose.getFloat("x",scene.world.spawnX),z=pose.getFloat("z",scene.world.spawnZ);
        float y=pose.getFloat("y",scene.world.floor(x,z));
        float supported=scene.world.floorNear(x,z,y);
        if(Float.isFinite(supported)&&scene.world.walkable(x,z,supported)){
            scene.runner.x=x;scene.runner.z=z;scene.runner.y=supported;
        }
        scene.yaw=pose.getFloat("yaw",scene.world.spawnYaw);
        scene.runner.heading=pose.getFloat("heading",scene.yaw);
        if(storyPoseTag(pendingCutscene,scene.birthday.saveState())!=null){
            scene.pitch=pose.getFloat("pitch",.035f);
            scene.desiredDistance=pose.getFloat("cameraDistance",3.85f);
        }
    }

    private void saveRun(Bundle b){
        synchronized(scene.rides){
            LiveCutscene live=scene.liveCutscene;
            boolean finished=live!=null&&live.finishedForSave();
            b.putInt(BIRTHDAY_PROGRESS,scene.birthday.saveAfterCutscene(finished?pendingCutscene:null));
            b.putInt(EASTER_EGGS,scene.easterEggs.mask());
            b.putInt(TRAVERSAL,scene.traversalProgress());
            b.putFloatArray(MARK_CHASE,scene.birthday.saveMarkChase());
            b.putString(BIRTHDAY_CUTSCENE,finished?null:pendingCutscene);
            b.putInt(CUTSCENE_POSITION,finished?0:birthdayCutscenePosition());
            b.putInt(LIVE_TIMELINE,LiveCutscene.TIMELINE_REVISION);
            b.putFloat("dayHour",scene.day.hour());
            b.putInt("inventory",scene.inventory.saveState());
            b.putInt("health",scene.vitals.health());
            b.putInt("territoryProgress",scene.couriers.progress.snapshot());
            b.putBoolean("territoryMode",scene.territoryMode());
            if(!scene.ready)return;
            Runner runner=scene.locationForSave();
            FenceClimb climb=runner.climb;
            boolean climbing=climb.active();
            b.putFloat("x",climbing?climb.safeX():runner.x);
            b.putFloat("z",climbing?climb.safeZ():runner.z);
            b.putFloat("y",climbing?climb.safeY():runner.y);
            b.putFloat("yaw",scene.hudYaw);
            b.putFloat("heading",climbing?climb.safeHeading():runner.heading);
            b.putFloat("pitch",scene.pitch);
            b.putFloat("cameraDistance",scene.desiredDistance);
            b.putFloatArray("rides",scene.rides.snapshot());
            b.putFloatArray("water",scene.water.snapshot());
        }
    }

    private void persistRun(Bundle b){
        String id=b.getString(BIRTHDAY_CUTSCENE);
        SharedPreferences.Editor edit=getPreferences(MODE_PRIVATE).edit().putFloat("dayHour",b.getFloat("dayHour"))
                .putInt("inventory",b.getInt("inventory")).putInt("health",b.getInt("health"))
                .putInt("territoryProgress",b.getInt("territoryProgress"))
                .putInt(BIRTHDAY_PROGRESS,b.getInt(BIRTHDAY_PROGRESS))
                .putInt(EASTER_EGGS,b.getInt(EASTER_EGGS,savedEasterEggs))
                .putInt(TRAVERSAL,b.getInt(TRAVERSAL,savedTraversal))
                .putString(BIRTHDAY_CUTSCENE,id).putInt(CUTSCENE_POSITION,b.getInt(CUTSCENE_POSITION))
                .putInt(LIVE_TIMELINE,LiveCutscene.TIMELINE_REVISION);
        String tag=storyPoseTag(id,b.getInt(BIRTHDAY_PROGRESS));
        if(tag!=null&&b.containsKey("x")){
            edit.putString(LIVE_POSE_CLIP,tag);
            for(String field:LIVE_POSE_FIELDS)edit.putFloat(LIVE_POSE_CLIP+"."+field,b.getFloat(field));
        }else edit.remove(LIVE_POSE_CLIP);
        edit.apply();
    }
    private boolean acceptsDesktopInput(){
        return active&&hasSurface&&panel==null&&!inCutscene()&&!checkpointBusy&&hasWindowFocus();
    }

    private void requestMountedPocketHint(){
        surface.queueEvent(scene::askMountedPocketHint);
    }

    @Override public boolean onKeyDown(int keyCode,KeyEvent event){
        if(keyCode==KeyEvent.KEYCODE_ESCAPE&&active&&hasSurface){
            if(event.getRepeatCount()==0){
                if(!skipCutscene()&&!mouseDrag.cancel()&&acceptsDesktopInput())showSettings();
            }
            return true;
        }
        if(keyCode==KeyEvent.KEYCODE_SPACE&&active&&hasSurface&&panel==null&&!checkpointBusy&&!inCutscene()){
            handledSpaceTime=Math.max(handledSpaceTime,event.getDownTime());
            if(event.getRepeatCount()==0)scene.jump();
            return true;
        }
        if(acceptsDesktopInput()){
            if(scene.desktopKeyDown(keyCode,event.getRepeatCount()))return true;
            switch(keyCode){
                case KeyEvent.KEYCODE_Q:
                    if(!scene.mountedPocketHintAvailable())break;
                    if(event.getRepeatCount()==0)requestMountedPocketHint();
                    return true;
                case KeyEvent.KEYCODE_F:
                    if(event.getRepeatCount()==0)scene.attack();
                    return true;
                case KeyEvent.KEYCODE_R:
                    if(event.getRepeatCount()==0)toggleBlades();
                    return true;
                case KeyEvent.KEYCODE_M:
                    if(event.getRepeatCount()==0)showMap();
                    return true;
                case KeyEvent.KEYCODE_I:
                    if(event.getRepeatCount()==0)showInventory();
                    return true;
                case KeyEvent.KEYCODE_Y:
                    if(!canTalkToNpc())break;
                    if(event.getRepeatCount()==0)showNpcMessage();
                    return true;
                case KeyEvent.KEYCODE_F2:
                    if(event.getRepeatCount()==0)showBirthdayCheckpoints();
                    return true;
                default:
                    break;
            }
        }
        return super.onKeyDown(keyCode,event);
    }

    @Override public boolean onKeyUp(int keyCode,KeyEvent event){
        if(scene!=null&&scene.desktopKeyUp(keyCode))return true;
        if(keyCode==KeyEvent.KEYCODE_ESCAPE&&active&&hasSurface)return true;
        if(keyCode==KeyEvent.KEYCODE_SPACE&&active&&hasSurface&&panel==null&&!checkpointBusy&&!inCutscene()){
            // Some Android input paths deliver only the release. Keep that recovery specific to climbing.
            long downTime=event.getDownTime();
            if(downTime>handledSpaceTime&&downTime>=spaceReadySince&&hasWindowFocus()&&!event.isCanceled()){
                handledSpaceTime=downTime;
                scene.climbOnSpaceRelease();
            }
            return true;
        }
        return super.onKeyUp(keyCode,event);
    }

    private boolean desktopMouse(MotionEvent event){
        if(!event.isFromSource(InputDevice.SOURCE_MOUSE)||!acceptsDesktopInput())return false;
        int action=event.getActionMasked();
        boolean secondary=(event.getButtonState()&MotionEvent.BUTTON_SECONDARY)!=0;
        boolean buttonEvent=action==MotionEvent.ACTION_BUTTON_PRESS||action==MotionEvent.ACTION_BUTTON_RELEASE;
        boolean rightButton=buttonEvent&&event.getActionButton()==MotionEvent.BUTTON_SECONDARY;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL
                ||(rightButton&&action==MotionEvent.ACTION_BUTTON_RELEASE))secondary=false;
        else if(rightButton)secondary=true;
        boolean down=action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_BUTTON_PRESS;
        boolean moved=action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_HOVER_MOVE;
        boolean handled=mouseDrag.update(secondary,down,moved,event.getX(),event.getY());
        if(handled&&(mouseDrag.dx()!=0||mouseDrag.dy()!=0)){
            float scale=3.4f/Math.max(1,controls.getHeight());
            scene.look(mouseDrag.dx()*scale,mouseDrag.dy()*scale*.72f);
        }
        return handled||rightButton;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event){
        return desktopMouse(event)||super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
        return desktopMouse(event)||super.dispatchGenericMotionEvent(event);
    }

    @Override public void onBackPressed(){
        if(!skipCutscene())super.onBackPressed();
    }

    private boolean inCutscene(){
        LiveCutscene live=scene.liveCutscene;
        return live!=null&&!live.inGameplay();
    }

    private boolean skipCutscene(){
        LiveCutscene live=scene.liveCutscene;
        if(live==null||live.inGameplay())return false;
        live.requestSkip();
        birthdayAudio.stop();
        scene.audio.stopVladVoice();
        return true;
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused){
            spaceReadySince=SystemClock.uptimeMillis();
            nextVoiceCheck=0;
            immersive();
        }else if(controls!=null){
            denisVoice.pause();motorcycleAmbience.pause();
            if(!checkingMicrophone())stopVoice();
            stopNpcSpeech();
            mouseDrag.reset();
            controls.reset();
        }
    }
    private void refreshDisplay(){
        Display display=surface.getDisplay();
        if(display==null)return;
        if(displayId!=display.getDisplayId()){
            displayId=display.getDisplayId();
            resetInteraction();
        }
        float hz=display.getRefreshRate();
        frameClock.setRefreshRate(hz);profile.setRefreshRate(hz);
    }
    @Override public void onDisplayAdded(int id){refreshDisplay();}
    @Override public void onDisplayRemoved(int id){refreshDisplay();}
    @Override public void onDisplayChanged(int id){refreshDisplay();}
    // Keep the API 29 listener type outside the Activity's fields on older Android releases.
    private static final class ThermalApi29 {
        static Runnable start(WalkActivity activity){
            PowerManager power=(PowerManager)activity.getSystemService(POWER_SERVICE);
            PowerManager.OnThermalStatusChangedListener listener=status->{
                if(!activity.active)return;
                activity.profile.setThermalState(status>=PowerManager.THERMAL_STATUS_MODERATE,
                        status>=PowerManager.THERMAL_STATUS_SEVERE);
                activity.applyProfile();
            };
            listener.onThermalStatusChanged(power.getCurrentThermalStatus());
            power.addThermalStatusListener(listener);
            return ()->power.removeThermalStatusListener(listener);
        }
    }
    @Override protected void onResume(){
        super.onResume();
        updates.onResume();
        scene.resetPresentationTime();surface.onResume();active=true;nextVoiceCheck=0;resetInteraction();
        displayManager.registerDisplayListener(this,null);
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        boolean online=prefs.getBoolean("npcAgentSpeech",false);
        scene.encounters.setRemoteEnabled(online,online);
        if(!prefs.contains("npcAgentSpeech"))keyWork.execute(()->{
            if(scene.npcKeys.hasKey())runOnUiThread(()->{
                if(active&&!isFinishing()&&!isDestroyed()&&!prefs.contains("npcAgentSpeech"))setNpcRemote(true);
            });
        });
        if(Build.VERSION.SDK_INT>=29)stopThermal=ThermalApi29.start(this);
        refreshDisplay();applyProfile();nextFrame();
        updateMicrophoneCheck();
    }
    @Override protected void onPause(){
        birthdayAudio.stop();
        denisVoice.pause();motorcycleAmbience.pause();
        hallMusic.stop();
        hallDoorAudio.pause();
        active=false;stopVoice();stopNpcSpeech();displayManager.unregisterDisplayListener(this);
        scene.encounters.setRemoteEnabled(false);
        if(stopThermal!=null){stopThermal.run();stopThermal=null;}
        applyProfile();nextFrame();resetInteraction();surface.onPause();
        Bundle saved=ordinaryRun;
        if(saved==null){saved=new Bundle();saveRun(saved);}
        persistRun(saved);
        storeEasterEggProgress();
        scene.audio.pause();super.onPause();
    }
    @Override protected void onDestroy(){
        if(birthdayAudio!=null)birthdayAudio.stop();
        if(denisVoice!=null)denisVoice.stop();
        if(motorcycleAmbience!=null)motorcycleAmbience.release();
        if(hallMusic!=null)hallMusic.stop();
        if(hallDoorAudio!=null)hallDoorAudio.release();
        if(updates!=null)updates.close();
        clearVoiceTranscript();
        if(voiceInput!=null)voiceInput.close();
        if(npcOutput!=null)npcOutput.close();
        if(scene!=null){scene.audio.release();scene.encounters.close();}
        keyWork.shutdown();
        super.onDestroy();
    }
    private int birthdayCutscenePosition(){
        LiveCutscene live=scene.liveCutscene;
        return live!=null?live.position():restoredCutscenePosition;
    }

    private void storeBirthdayProgress(){
        if(ordinaryRun!=null)return;
        savedBirthdayProgress=scene.birthday.saveState();
        if(scene.ready&&(scene.birthday.hasUnreadSeryogaNote()||LiveCutscene.Shot.HAT_SHOP.id.equals(pendingCutscene))){
            Bundle handoff=new Bundle();
            saveRun(handoff);
            persistRun(handoff);
            return;
        }
        SharedPreferences.Editor edit=getPreferences(MODE_PRIVATE).edit().putInt(BIRTHDAY_PROGRESS,savedBirthdayProgress)
                .putString(BIRTHDAY_CUTSCENE,pendingCutscene).putInt(CUTSCENE_POSITION,birthdayCutscenePosition())
                .putInt(LIVE_TIMELINE,LiveCutscene.TIMELINE_REVISION).putInt("inventory",scene.inventory.saveState());
        if(LiveCutscene.Shot.forClip(pendingCutscene)==null)edit.remove(LIVE_POSE_CLIP);
        edit.apply();
    }

    private boolean showBirthdayCutscene(){
        LiveCutscene playing=scene.liveCutscene;
        if(playing!=null){
            if(!playing.finished())return false;
            scene.liveCutscene=null;
            finishBirthdayCutscene(!playing.inGameplay());
            return !playing.inGameplay();
        }
        if(pendingCutscene==null)pendingCutscene=scene.birthday.pollClip();
        if(pendingCutscene==null)pendingCutscene=scene.pollEasterCutscene();
        if(pendingCutscene==null)return false;
        LiveCutscene.Shot shot=LiveCutscene.Shot.forClip(pendingCutscene);
        if(!scene.ready)return false;
        if(shot==null){
            finishBirthdayCutscene(true);
            return true;
        }
        storeBirthdayProgress();
        denisVoice.pause();motorcycleAmbience.pause();
        stopVoice();
        LiveCutscene story=new LiveCutscene(shot,restoredCutscenePosition,scene.markRiding);
        if(story.poursWater()||shot.easterEgg()!=null||shot==LiveCutscene.Shot.GRISHA_BALCONY
                ||shot==LiveCutscene.Shot.CANAL_LIFT||shot==LiveCutscene.Shot.EPILOGUE)story.followAudio();
        if(!story.inGameplay()){
            resetInteraction();
            scene.audio.pause();
        }
        scene.liveCutscene=story;
        return false;
    }

    private void finishBirthdayCutscene(boolean controlsWereBlocked){
        birthdayAudio.stop();
        LiveCutscene.Shot shot=LiveCutscene.Shot.forClip(pendingCutscene);
        EasterEggProgress.Egg egg=shot==null?null:shot.easterEgg();
        if(egg!=null){
            scene.completeEasterCutscene(egg);
            storeEasterEggProgress();
        }else scene.birthday.completeClip(pendingCutscene);
        pendingCutscene=null;
        restoredCutscenePosition=0;
        storeBirthdayProgress();
        if(controlsWereBlocked)resumeAfterBirthdayCutscene();
    }

    private void resumeAfterBirthdayCutscene(){
        nextVoiceCheck=0;
        resetInteraction();
        applyProfile();
        nextFrame();
        immersive();
    }

    private void storeEasterEggProgress(){
        if(ordinaryRun!=null)return;
        int completed=scene.easterEggs.mask();
        if(completed==savedEasterEggs)return;
        savedEasterEggs=completed;
        getPreferences(MODE_PRIVATE).edit().putInt(EASTER_EGGS,completed).apply();
    }

    @Override public void doFrame(long now){
        if(!active||!hasSurface||panel!=null||checkpointBusy)return;
        boolean finishedCutscene=showBirthdayCutscene();
        updateSettingsButton();
        if(finishedCutscene)return;
        storeEasterEggProgress();
        int traversal=scene.traversalProgress();
        if(ordinaryRun==null&&savedTraversal!=traversal){
            savedTraversal=traversal;
            getPreferences(MODE_PRIVATE).edit().putInt(TRAVERSAL,traversal).apply();
        }
        if(scene.ready&&scene.liveCutscene==null&&scene.birthday.hasUnreadSeryogaNote()){
            showSeryogaNote(true);
            return;
        }
        if(scene.ready&&ordinaryRun==null&&scene.liveCutscene==null&&pendingCutscene==null
                &&!scene.insideGrishaHall()&&hasWindowFocus()&&updates.offerIfReady())return;
        if(hasWindowFocus()){
            String spoken=null;
            BoatDialogue.Line boat=null;
            PoliceWindow.Playback window=scene.policeWindow.playback();
            boolean storyAudio=scene.liveCutscene!=null||pendingCutscene!=null;
            if(window==null&&!storyAudio&&scene.hallDoorCaption==null){
                spoken=scene.birthday.subtitle();
                if(spoken==null){
                    boat=scene.boatSpeech;
                    spoken=boat==null?scene.ambientStoryCaption():boat.speaker+": "+boat.text;
                }
            }
            updateNpcSpeech(window==null&&!storyAudio&&scene.hallDoorCaption==null&&spoken==null);
            voiceInput.setNpcPlayback(npcOutput.playbackStarted()&&playingNpcSpeech!=null?playingNpcSpeech.line:null);
            if(window!=null&&storyAudio)denisVoice.pause();
            else denisVoice.update(spoken,boat,scene.boatSpeechOffset,window);
            if(controls.micId>=0||scene.liveCutscene!=null||pendingCutscene!=null||scene.insideGrishaHall())motorcycleAmbience.pause();
            else motorcycleAmbience.update(scene.motorVolumeLeft,scene.motorVolumeRight,scene.motorPitch);
        }
        birthdayAudio.update(scene.liveCutscene);
        hallMusic.update(scene.insideGrishaHall(),scene.hallFighting);
        hallDoorAudio.update(scene.insideGrishaHall(),scene.hallDoorAudioLevel,scene.hallDoorCue);
        int birthdayProgress=scene.birthday.saveState();
        if(ordinaryRun==null&&birthdayProgress!=savedBirthdayProgress){
            savedBirthdayProgress=birthdayProgress;
            getPreferences(MODE_PRIVATE).edit().putInt(BIRTHDAY_PROGRESS,birthdayProgress).apply();
        }
        boolean nearby=scene.voiceNearby;
        if(nearby!=lastVoiceNearby||now>=nextVoiceCheck){
            lastVoiceNearby=nearby;
            nextVoiceCheck=now+VOICE_CHECK_NANOS;
            updateVoiceInput();
        }
        if(scene.softwareGpu&&profile.useSoftwareRenderer())applyProfile();
        if(frameClock.draw(now,profile.targetFps())){
            scene.presentAt(now,profile.targetFps());
            surface.requestRender();controls.invalidate();
            if(scene.ready&&profile.record(now,scene.frames))applyProfile();
        }
        Choreographer scheduler=Choreographer.getInstance();
        long delay=profile.targetFps()<=30?frameClock.callbackDelayMillis(System.nanoTime()):0;
        if(delay>0)scheduler.postFrameCallbackDelayed(this,delay);
        else scheduler.postFrameCallback(this);
    }

    static final class Controls extends View{
        final Scene scene;
        NpcVoiceInput.Status voiceStatus=NpcVoiceInput.Status.IDLE;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint speechPaint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private StaticLayout speechLayout;
        private String lastSpeech;
        private int speechWidth;
        final Typeface bold=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        final Typeface plain=Typeface.create("sans-serif",Typeface.NORMAL);
        final Path arrow=new Path();
        final float density;
        float baseX,baseY,kx,ky,lastX,lastY,stickRadius,jumpX,jumpY,jumpR;
        int moveId=-1,lookId=-1,jumpId=-1,attackId=-1,guardId=-1;
        int interactId=-1,pocketHintId=-1,webId=-1,micId=-1;
        int stickGeneration;
        int pinchId=-1;
        float previousSpan;
        long firstReady=-1;
        boolean touched;
        Controls(Context context,Scene scene){super(context);this.scene=scene;density=getResources().getDisplayMetrics().density;setFocusable(true);}
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            stickRadius=Math.min(48*density,h*.15f);jumpR=stickRadius*.69f;
            jumpX=w-1.43f*stickRadius;jumpY=h-1.29f*stickRadius;rest();
        }
        void rest(){kx=ky=0;baseX=stickRadius*1.62f;baseY=getHeight()-stickRadius*1.42f;}
        void reset(){
            ((WalkActivity)getContext()).cancelHeldVoice();
            moveId=lookId=jumpId=attackId=guardId=pinchId=interactId=pocketHintId=webId=micId=-1;
            previousSpan=0;rest();scene.release();
        }
        void syncRideInput(){
            int generation=scene.rideInputGeneration;
            if(stickGeneration!=generation){stickGeneration=generation;moveId=-1;rest();}
        }
        float actionY(){return jumpY-2.0f*jumpR;}
        float actionX(){return getWidth()-2.10f*stickRadius;}
        float pocketHintY(){return actionY()-1.50f*jumpR;}
        float webY(){
            if(scene.mountedPocketHintAvailable())return pocketHintY()-1.50f*jumpR;
            return scene.actionLabel==null?actionY():pocketHintY();
        }
        float attackX(){return jumpX-2.16f*jumpR;}
        float guardX(){return attackX()-2.16f*jumpR;}
        boolean actionHit(float x,float y,float centreY){
            return Math.abs(x-actionX())<=1.72f*jumpR&&Math.abs(y-centreY)<=.70f*jumpR;
        }
        void drawActionButton(Canvas c,String caption,float y,boolean pressed){
            float x=actionX();
            fill(pressed?0xd28a7352:0xc3314945);
            c.drawRoundRect(x-1.67f*jumpR,y-.55f*jumpR,x+1.67f*jumpR,y+.55f*jumpR,.45f*jumpR,.45f*jumpR,paint);
            paint.setTypeface(bold);paint.setTextSize(11*density);
            float font=11*density*Math.min(1f,3.02f*jumpR/paint.measureText(caption));
            label(c,caption,x,y+font*.31f,font,0xfffaf3dd,true,true);
        }
        void drawFightButton(Canvas c,float x,String name,boolean held){
            fill(held?0xd28a7352:0xaf34433e);c.drawCircle(x,jumpY,jumpR,paint);
            ring(c,x,jumpY,jumpR,0xa4f4edcf,1.2f*density);
            label(c,name,x,jumpY+3.4f*density,10*density,0xfffbf4df,true,true);
        }
        void fill(int color){paint.setStyle(Paint.Style.FILL);paint.setColor(color);}
        void ring(Canvas c,float x,float y,float r,int colour,float width){
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setColor(colour);c.drawCircle(x,y,r,paint);paint.setStyle(Paint.Style.FILL);
        }
        void label(Canvas c,String s,float x,float y,float size,int color,boolean strong,boolean center){
            fill(color);paint.setTypeface(strong?bold:plain);paint.setTextSize(size);paint.setTextAlign(center?Paint.Align.CENTER:Paint.Align.LEFT);c.drawText(s,x,y,paint);
        }
        @Override protected void onDraw(Canvas c){
            float d=density,w=getWidth(),h=getHeight();
            if(!scene.ready){
                c.drawColor(0xff253b40);label(c,getContext().getString(R.string.game_title),w/2,h/2,24*d,0xfff3eee2,true,true);
                label(c,"Загружаем квартал…",w/2,h/2+27*d,13*d,0xffd1d9d2,false,true);return;
            }
            LiveCutscene live=scene.liveCutscene;
            if(live!=null&&!live.inGameplay()){
                drawCutscene(c,live,w,h,d);
                return;
            }
            int health=scene.vitals.health();
            if(health==0){
                drawDown(c,w,h,d);
                return;
            }
            if(firstReady<0)firstReady=SystemClock.uptimeMillis();
            float radarR=Math.min(40*d,h*.095f);
            BirthdayScenario.Stage birthday=scene.birthday.stage();
            NpcSystem.GuideView guide=scene.npcGuidance();
            scene.map.drawRadar(c,radarR+13*d,radarR+12*d,radarR,scene.hudX,scene.hudZ,scene.hudYaw,scene.hudHeading,scene.world.boundary,
                    scene.territoryMode()?scene.couriers.progress:null,birthday,scene.markGoalX,scene.markGoalZ,guide);
            drawHealth(c,health,radarR*2+22*d,d);
            if(scene.voiceNearby)drawVoiceStatus(c,voiceTop(),d);
            if(((WalkActivity)getContext()).showsHoldMicrophone()
                    &&(scene.voiceNearby||micId>=0||voiceStatus==NpcVoiceInput.Status.PROCESSING))drawHoldMicrophone(c,d);
            String territory=scene.territoryStatus;
            if(territory!=null){
                paint.setTypeface(bold);paint.setTextSize(11*d);
                float half=paint.measureText(territory)/2+8*d;
                fill(0xcd2d4141);c.drawRoundRect(w/2-half,42*d,w/2+half,61*d,7*d,7*d,paint);
                label(c,territory,w/2,55*d,11*d,0xfffaf4e4,true,true);
            }
            drawBirthday(c,birthday,w/2,d);
            if(scene.webNotice)drawWebNotice(c,w/2,d);
            else drawEasterEggNotice(c,w/2,d);
            syncRideInput();
            fill(0x63313d3c);c.drawCircle(baseX,baseY,stickRadius,paint);
            ring(c,baseX,baseY,stickRadius,0x94fff9df,1.25f*d);
            fill(0xb5f7f3e0);c.drawCircle(baseX+kx*stickRadius*.68f,baseY+ky*stickRadius*.68f,stickRadius*.31f,paint);
            RideSystem.Kind riding=scene.riding;
            boolean onFoot=riding==null&&!scene.inWater;
            String actionLabel=scene.actionLabel;
            if(riding!=null){
                label(c,(scene.npcPassenger?"Пассажир":riding.label)+"  ·  "+scene.rideKph+" км/ч",w/2,29*d,13*d,0xfffaf6e8,true,true);
            }else if(onFoot){
                fill(jumpId>=0?0xb3a9986a:0x90364342);c.drawCircle(jumpX,jumpY,jumpR,paint);
                ring(c,jumpX,jumpY,jumpR,0x9cf4edcf,1.2f*d);
                float u=jumpR*.32f;
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.5f*d);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(0xfffbf4d9);
                arrow.reset();arrow.moveTo(jumpX-u,jumpY+.16f*u);arrow.lineTo(jumpX,jumpY-.86f*u);arrow.lineTo(jumpX+u,jumpY+.16f*u);
                c.drawPath(arrow,paint);c.drawLine(jumpX,jumpY-.72f*u,jumpX,jumpY+u,paint);paint.setStyle(Paint.Style.FILL);
            }
            if(scene.markRiding)label(c,"Марк  ·  "+scene.rideKph+" км/ч",w/2,29*d,13*d,0xfffaf6e8,true,true);
            if(scene.inWater)
                label(c,scene.paddling?"SUP":"Силы  "+Math.round(100*scene.swimStamina)+"%",w/2,29*d,13*d,0xfffaf6e8,true,true);
            if(onFoot&&scene.attackAvailable){
                String hallMove=scene.hallMoveLabel;
                String attack=scene.hallGrabbed?"Вырваться":hallMove!=null?hallMove:
                        scene.inventory.isEquipped()?"Клинки":"Удар";
                drawFightButton(c,attackX(),attack,attackId>=0);
                if(!scene.hallGrabbed)drawFightButton(c,guardX(),"Блок",guardId>=0);
            }
            NpcEncounters.Speech speech=((WalkActivity)getContext()).npcCaption();
            String voiceStatus=scene.encounters.voiceStatus();
            if(voiceStatus!=null&&(speech==null||!speech.spoken&&speech.emotion==NpcDialogue.Emotion.CALM))
                drawSpeech(c,voiceStatus,w,h,d);
            else if(speech!=null)drawSpeech(c,speech.caption,w,h,d);
            else if(guide!=null)drawSpeech(c,guide.caption,w,h,d);
            if(scene.mountedPocketHintAvailable())drawActionButton(c,Scene.ASK_SERYOGA,pocketHintY(),pocketHintId>=0);
            if(scene.webAvailable)drawActionButton(c,"Паутина",webY(),webId>=0);
            if(actionLabel!=null){
                float x=actionX(),y=actionY();
                drawActionButton(c,actionLabel,y,interactId>=0);
                float progress=scene.paintProgress;
                if(progress>0f){
                    float left=x-1.35f*jumpR,right=x+1.35f*jumpR,top=y+.42f*jumpR;
                    fill(0xff243d45);c.drawRoundRect(left,top,right,top+3*d,1.5f*d,1.5f*d,paint);
                    fill(0xff75c8ff);c.drawRoundRect(left,top,left+(right-left)*progress,top+3*d,1.5f*d,1.5f*d,paint);
                }
            }
            String notice=scene.rideNotice;
            long elapsed=SystemClock.uptimeMillis()-firstReady;
            if(notice!=null||scene.atEdge||(riding==null&&!scene.markRiding&&!touched&&elapsed<9000)){
                String hint=notice!=null?notice:scene.atEdge?"Граница тестового участка":elapsed<4500?
                        "Слева — бег     •     Справа — обзор     •     ↑ Прыжок":"Подойдите к велосипеду или самокату рядом со стартом";
                paint.setTypeface(plain);paint.setTextSize(12*d);float half=paint.measureText(hint)/2+12*d;
                fill(0xb02c3939);c.drawRoundRect(w/2-half,h-38*d,w/2+half,h-12*d,12*d,12*d,paint);
                label(c,hint,w/2,h-20*d,12*d,0xfffcf6e7,false,true);
            }
        }
        private void drawWebNotice(Canvas c,float x,float d){
            paint.setTypeface(bold);paint.setTextSize(12*d);
            float half=paint.measureText(Scene.WEB_UNLOCK)*.5f+14*d;
            fill(0xdd253f43);c.drawRoundRect(x-half,111*d,x+half,152*d,8*d,8*d,paint);
            label(c,Scene.WEB_UNLOCK,x,128*d,12*d,0xfffaf6e7,true,true);
            label(c,"Удерживай кнопку «Паутина» или T",x,144*d,10*d,0xffd3e5e2,false,true);
        }

        private void drawCutscene(Canvas c,LiveCutscene live,float w,float h,float d){
            float bar=h*.065f*live.cameraWeight();
            fill(0xff14201f);
            c.drawRect(0,0,w,bar,paint);
            c.drawRect(0,h-bar,w,h,paint);

            String title=live.title();
            if(title!=null){
                paint.setTypeface(bold);paint.setTextSize(25*d);
                float half=Math.min(w*.48f,paint.measureText(title)/2+18*d);
                fill(0xe520302e);
                c.drawRoundRect(w/2-half,h*.18f,w/2+half,h*.18f+43*d,8*d,8*d,paint);
                label(c,title,w/2,h*.18f+28*d,25*d,0xfff9eedb,true,true);
            }
            String line=live.caption();
            if(line==null&&live.atVlad())line=scene.vladCrowd.caption();
            if(line!=null)drawCutsceneCaption(c,line,w,h-bar-15*d,d);
            float fade=live.fade();
            if(fade>0f){
                fill(Math.round(fade*255f)<<24|0x141e1e);
                c.drawRect(0,0,w,h,paint);
            }
            if(!live.finished()){
                fill(0xe52d4140);
                c.drawRoundRect(w-112*d,12*d,w-12*d,43*d,8*d,8*d,paint);
                label(c,"Пропустить",w-62*d,32*d,12*d,0xfffbf4df,true,true);
            }
        }

        private void drawCutsceneCaption(Canvas c,String line,float w,float baseline,float d){
            paint.setTypeface(bold);paint.setTextSize(14*d);
            int fit=paint.breakText(line,true,Math.min(w-42*d,540*d),null);
            String first=line,second=null;
            if(fit>0&&fit<line.length()){
                int split=line.lastIndexOf(' ',fit);
                if(split<=0)split=fit;
                first=line.substring(0,split);
                second=line.substring(split).trim();
            }
            float half=Math.max(paint.measureText(first),second==null?0f:paint.measureText(second))/2+13*d;
            float top=baseline-(second==null?19:37)*d;
            fill(0xe31e2d2c);
            c.drawRoundRect(w/2-half,top,w/2+half,baseline+8*d,8*d,8*d,paint);
            label(c,first,w/2,baseline-(second==null?0:18)*d,14*d,0xfffff3df,true,true);
            if(second!=null)label(c,second,w/2,baseline,14*d,0xfffff3df,true,true);
        }

        private void drawEasterEggNotice(Canvas c,float centre,float d){
            String notice=scene.easterEggs.notice(android.os.SystemClock.uptimeMillis());
            if(notice==null)return;
            paint.setTypeface(bold);paint.setTextSize(13*d);
            float half=paint.measureText(notice)*.5f+12*d, bottom=c.getHeight()-52*d;
            fill(0xde203332);
            c.drawRoundRect(centre-half,bottom-27*d,centre+half,bottom,8*d,8*d,paint);
            label(c,notice,centre,bottom-9*d,13*d,0xffffdd96,true,true);
        }

        private void drawBirthday(Canvas c,BirthdayScenario.Stage stage,float centre,float d){
            LiveCutscene live=scene.liveCutscene;
            String doorLine=scene.hallDoorCaption;
            String line=doorLine!=null?doorLine:live!=null&&live.inGameplay()?live.caption():scene.birthday.subtitle();
            String ambientLine=line==null&&live==null?scene.ambientStoryCaption():null;
            if(ambientLine!=null)line=ambientLine;
            if(line==null&&live==null)line=scene.vladCrowd.caption();
            float width=Math.min(centre-6*d,144*d);
            fill(0xca293b39);c.drawRoundRect(centre-width,66*d,centre+width,105*d,7*d,7*d,paint);
            label(c,stage.progress,centre,81*d,13*d,0xffffdd96,true,true);
            int remaining=scene.hallRemaining;
            String doorObjective=scene.hallDoorObjective;
            String objective=scene.hallGrabbed?"Захват · дважды нажми «Вырваться»":remaining<0?stage.objective:
                    remaining==0?doorObjective:"Соперниц осталось "+remaining+" из 5";
            if(objective!=null)label(c,objective,centre,97*d,11*d,0xfff8f5e7,false,true);
            if(ambientLine!=null){
                drawCutsceneCaption(c,ambientLine,2*centre,153*d,d);
            }else if(line!=null&&(doorLine!=null||live!=null&&live.inGameplay())){
                drawCutsceneCaption(c,line,2*centre,138*d,d);
            }else if(line!=null){
                paint.setTypeface(plain);paint.setTextSize(12*d);
                float half=Math.min(centre-6*d,paint.measureText(line)/2+9*d);
                fill(0xde203332);c.drawRoundRect(centre-half,112*d,centre+half,136*d,7*d,7*d,paint);
                c.save();c.clipRect(centre-half,112*d,centre+half,136*d);
                label(c,line,centre,128*d,12*d,0xfffcf4df,false,true);
                c.restore();
            }
        }
        private void drawHealth(Canvas c,int health,float top,float d){
            float left=13*d,width=82*d;
            fill(0xb5283532);
            c.drawRoundRect(left,top,left+width,top+23*d,6*d,6*d,paint);
            label(c,"Здоровье",left+6*d,top+11*d,10*d,0xfff9f5e8,true,false);
            label(c,Integer.toString(health),left+69*d,top+11*d,10*d,0xfff9f5e8,true,true);
            fill(0xff52615a);
            c.drawRoundRect(left+6*d,top+15*d,left+width-6*d,top+19*d,2*d,2*d,paint);
            fill(health>25?0xff89ad93:0xffeb9989);
            c.drawRoundRect(left+6*d,top+15*d,left+6*d+(width-12*d)*health/HeroVitals.MAX_HEALTH,
                    top+19*d,2*d,2*d,paint);
        }
        float voiceTop(){return Math.min(40*density,getHeight()*.095f)*2+50*density;}
        float microphoneTop(){return voiceTop()+31*density;}
        float microphoneX(){return 37*density;}
        private void drawHoldMicrophone(Canvas c,float d){
            float x=microphoneX(),y=microphoneTop()+24*d;
            boolean recording=micId>=0&&voiceStatus==NpcVoiceInput.Status.LISTENING;
            boolean busy=voiceStatus==NpcVoiceInput.Status.PROCESSING||micId>=0;
            fill(recording?0xf28a453b:busy?0xec615745:0xdc2f4540);
            c.drawCircle(x,y,23*d,paint);
            ring(c,x,y,23*d,0xa4f4edcf,1.2f*d);
            fill(busy&&!recording?0xfff2cf93:0xfff9f5e8);
            c.drawRoundRect(x-3.5f*d,y-10*d,x+3.5f*d,y+3*d,3.5f*d,3.5f*d,paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f*d);
            c.drawArc(x-7*d,y-5*d,x+7*d,y+8*d,0,180,false,paint);
            c.drawLine(x,y+8*d,x,y+12*d,paint);
            c.drawLine(x-4*d,y+12*d,x+4*d,y+12*d,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        private void drawVoiceStatus(Canvas c,float y,float d){
            boolean listening=voiceStatus==NpcVoiceInput.Status.LISTENING;
            fill(0xd72f4540);
            c.drawRoundRect(13*d,y,109*d,y+25*d,6*d,6*d,paint);
            String name=scene.voiceListener;
            label(c,name==null?"Поговорить":name,23*d,y+17*d,11*d,0xfff9f5e8,true,false);
            if(listening){
                fill(0xff89dca2);
                c.drawCircle(99*d,y+12*d,2.5f*d,paint);
            }
        }
        private void drawDown(Canvas c,float w,float h,float d){
            c.drawColor(0x88262c2b);
            label(c,Runner.PLAYER_NAME+" потерял сознание",w/2,h/2-12*d,19*d,0xfff9f5e8,true,true);
            float x=w/2,y=h/2+30*d;
            fill(0xef36504a);
            c.drawRoundRect(x-91*d,y-20*d,x+91*d,y+20*d,8*d,8*d,paint);
            label(c,"Вернуться на старт",x,y+5*d,14*d,0xfff9f5e8,true,true);
        }
        private void drawSpeech(Canvas c,String caption,float w,float h,float d){
            if(caption.startsWith("Денис:"))caption=Runner.PLAYER_NAME+caption.substring("Денис".length());
            int limit=Math.max(1,Math.round(Math.min(420*d,w*.62f)));
            if(!caption.equals(lastSpeech)||speechWidth!=limit){
                speechPaint.setTypeface(plain);
                speechPaint.setTextSize(13*d);
                speechPaint.setColor(0xfff9f4e6);
                int width=Math.max(1,Math.min(limit,(int)Math.ceil(speechPaint.measureText(caption))));
                speechLayout=StaticLayout.Builder.obtain(caption,0,caption.length(),speechPaint,width)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
                lastSpeech=caption;
                speechWidth=limit;
            }
            float left=(w-speechLayout.getWidth())*.5f,bottom=h-54*d,top=bottom-speechLayout.getHeight();
            fill(0xcf252f2f);
            c.drawRoundRect(left-12*d,top-7*d,w-left+12*d,bottom+7*d,8*d,8*d,paint);
            c.save();
            c.translate(left,top);
            speechLayout.draw(c);
            c.restore();
        }
        void move(float x,float y){
            float dx=(x-baseX)/stickRadius,dy=(y-baseY)/stickRadius;
            float len=(float)Math.hypot(dx,dy);
            float scale=Math.max(1,len);kx=dx/scale;ky=dy/scale;
            if(len<.09f)scene.stick(stickGeneration,0,0);else scene.stick(stickGeneration,kx,-ky);
        }
        private boolean doorHit(float x,float y){
            GrishaHall.DoorTarget door=scene.hallDoorTarget;
            return door!=null&&door.hits(x/getWidth(),y/getHeight());
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_CANCEL){reset();return true;}
            LiveCutscene live=scene.liveCutscene;
            if(live!=null&&!live.inGameplay()){
                if(action==MotionEvent.ACTION_DOWN&&e.getX()>=getWidth()-115*density&&e.getY()<=52*density)
                    ((WalkActivity)getContext()).skipCutscene();
                return true;
            }
            if(!scene.vitals.alive()){
                if(action==MotionEvent.ACTION_DOWN&&Math.abs(e.getX()-getWidth()/2f)<=91*density
                        &&Math.abs(e.getY()-getHeight()/2f-30*density)<=20*density){
                    reset();scene.requestRespawn();
                }
                return true;
            }
            syncRideInput();
            int idx=e.getActionIndex(),id=e.getPointerId(idx);
            float x=e.getX(idx),y=e.getY(idx);
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
                if(scene.mountedPocketHintAvailable()&&actionHit(x,y,pocketHintY())){
                    if(pocketHintId<0){
                        pocketHintId=id;
                        ((WalkActivity)getContext()).requestMountedPocketHint();
                    }
                    return true;
                }
                WalkActivity activity=(WalkActivity)getContext();
                float micTop=microphoneTop();
                if(activity.showsHoldMicrophone()&&scene.voiceNearby
                        &&Math.abs(x-microphoneX())<=24*density&&y>=micTop&&y<=micTop+48*density){
                    if(micId<0&&activity.beginHeldVoice())micId=id;
                    invalidate();
                    return true;
                }
                float radarR=Math.min(40*density,getHeight()*.095f);
                float talkTop=voiceTop();
                if(action==MotionEvent.ACTION_DOWN&&scene.voiceNearby&&x>=13*density&&x<=109*density
                        &&y>=talkTop&&y<=talkTop+25*density){
                    reset();((WalkActivity)getContext()).showNpcMessage();return true;
                }
                boolean mapTap=Math.hypot(x-radarR-13*density,y-radarR-12*density)<=radarR;
                if(action==MotionEvent.ACTION_DOWN&&y>=66*density&&y<=105*density&&Math.abs(x-getWidth()/2f)<=144*density){
                    reset();((WalkActivity)getContext()).showBirthdayChecklist();return true;
                }
                if(action==MotionEvent.ACTION_DOWN&&mapTap){
                    reset();activity.showMap();return true;
                }
                boolean onFoot=scene.riding==null&&!scene.inWater;
                if(scene.webAvailable&&actionHit(x,y,webY())){
                    if(webId<0){webId=id;scene.holdWeb(true);}
                }else if(scene.actionLabel!=null&&actionHit(x,y,actionY())){
                    if(interactId<0){interactId=id;scene.interact();}
                }else if(doorHit(x,y)){
                    scene.knockHallDoor();
                }else if(onFoot&&scene.attackAvailable&&!scene.hallGrabbed&&Math.hypot(x-guardX(),y-jumpY)<=jumpR*1.08f){
                    if(guardId<0){guardId=id;scene.guard(true);}
                }else if(onFoot&&scene.attackAvailable&&Math.hypot(x-attackX(),y-jumpY)<=jumpR*1.08f){
                    if(attackId<0){attackId=id;scene.attack();}
                }else if(onFoot&&Math.hypot(x-jumpX,y-jumpY)<jumpR*1.24f&&jumpId==-1){jumpId=id;scene.jump();}
                else if(x<getWidth()*.47f&&moveId==-1){moveId=id;baseX=x;baseY=y;move(x,y);}
                else if(lookId==-1){lookId=id;lastX=x;lastY=y;}
                else if(x>=getWidth()*.47f&&pinchId==-1){
                    int first=e.findPointerIndex(lookId);
                    if(first>=0){pinchId=id;previousSpan=(float)Math.hypot(x-e.getX(first),y-e.getY(first));}
                }
            }else if(action==MotionEvent.ACTION_MOVE){
                int a=lookId<0?-1:e.findPointerIndex(lookId),b=pinchId<0?-1:e.findPointerIndex(pinchId);
                if(a>=0&&b>=0){
                    float span=(float)Math.hypot(e.getX(a)-e.getX(b),e.getY(a)-e.getY(b));
                    if(previousSpan>6*density)scene.zoom(span/previousSpan);
                    previousSpan=span;
                }
                for(int i=0;i<e.getPointerCount();i++){
                    int ptr=e.getPointerId(i);float xx=e.getX(i),yy=e.getY(i);
                    if(ptr==moveId){move(xx,yy);if(Math.hypot(kx,ky)>.35)touched=true;}
                    if(ptr==lookId){
                        float k=3.4f/Math.max(1,getHeight());
                        if(pinchId==-1)scene.look((xx-lastX)*k,(yy-lastY)*k*.72f);
                        lastX=xx;lastY=yy;
                    }
                }
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
                if(id==micId){
                    micId=-1;
                    ((WalkActivity)getContext()).endHeldVoice();invalidate();
                }
                if(id==moveId){moveId=-1;rest();scene.stick(stickGeneration,0,0);}
                if(id==lookId){
                    lookId=pinchId;pinchId=-1;int remaining=lookId<0?-1:e.findPointerIndex(lookId);
                    if(remaining>=0){lastX=e.getX(remaining);lastY=e.getY(remaining);}
                }
                if(id==pinchId)pinchId=-1;
                if(id==jumpId)jumpId=-1;
                if(id==attackId)attackId=-1;
                if(id==guardId){guardId=-1;scene.guard(false);}
                if(id==pocketHintId)pocketHintId=-1;
                if(id==webId){webId=-1;scene.holdWeb(false);}
                if(id==interactId){interactId=-1;scene.endInteraction();}
            }
            return true;
        }
    }
}
