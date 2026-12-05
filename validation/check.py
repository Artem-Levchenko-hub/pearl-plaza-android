"""Verify the packaged map and production character simulation with JDK 17."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from check_npc import keystore_stub

root=Path(__file__).resolve().parents[1]
sources=sorted((root/'validation').rglob('*.java'))
sources.extend(root/'tools/tests'/name for name in ('HeroCombatSmoke.java','ClinicConversationCheck.java','SchoolElephantCheck.java'))
sources.extend(root/'app/src/main/java/ru/pearl/walk'/name for name in (
    'GroundRelief.java','World.java','IndoorSupport.java','Runner.java','FenceClimb.java','StrideDynamics.java','FootPlacement.java','GaitPose.java',
    'FrameClock.java','RenderProfile.java','RideSystem.java','BikeRig.java','MotorcycleRig.java','GrishaMotorcycles.java',
    'WaterSystem.java','SwimPose.java','BoatDialogue.java',
    'ChaseCamera.java','HeroVitals.java','ImpactEffects.java','ImpactAudio.java',
    'NpcSystem.java','NpcRagdoll.java','NpcAgent.java','NpcAgency.java','NpcDialogue.java','NpcMemory.java','NpcResidents.java','NpcNavigation.java',
    'NpcPlaces.java','NpcPlaceTopic.java','NpcOuting.java',
    'NpcDailyClip.java','NpcDailySite.java',
    'NpcMobility.java','NpcDriveNavigation.java',
    'TerritorySystem.java','CourierCyclist.java','CourierTerritories.java','BirthdayScenario.java',
    'LiveCutscene.java','BirthdayStageData.java','BirthdayCheckpoint.java','MarkEncounter.java','VladCrowd.java','GrishaHall.java',
    'EasterEggProgress.java','EasterEggCheckpoint.java','TraversalCheckpoint.java','ClinicConversation.java','HatShop.java','SchoolElephant.java','PoliceWindow.java',
    'ChalkCircle.java','ChalkCircleFigure.java','CanalFisherman.java',
    'SeryogaStaging.java','HallMoves.java','FoodCourtWindow.java','FoodCourtGlass.java','RoofHaySite.java','RoofHayLeap.java','WebSwing.java',
    'HeroCombat.java','HeroMelee.java','HeroInventory.java','TideBladeMesh.java','TideBladeGeometry.java','BladeTrail.java','AndroidRelease.java'))
def jdk(tool):
    if os.environ.get('JAVA_HOME'):
        return str(Path(os.environ['JAVA_HOME'])/'bin'/(tool+'.exe' if os.name=='nt' else tool))
    return shutil.which(tool) or tool

with tempfile.TemporaryDirectory() as tmp:
    tmp=Path(tmp)
    jar=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else tmp/'json.jar'
    if len(sys.argv)==1:
        urllib.request.urlretrieve('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar',jar)
    if hashlib.sha256(jar.read_bytes()).hexdigest()!='3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed':
        raise ValueError('Expected org.json:json:20240303')
    sources.append(keystore_stub(tmp))
    subprocess.run([jdk('javac'),'-encoding','UTF-8','-cp',str(jar),'-d',str(tmp),*map(str,sources)],cwd=root,check=True)
    for test in ('Check','MotionCheck','StrideCheck','MotionMetrics','FootCheck','GaitCheck','FrameClockCheck','RenderProfileCheck',
                 'RunReleaseCheck','RideCheck','RideNpcCheck','MotorcycleCheck','RideWaterCheck','NpcWaterMobilityCheck',
                 'NpcMobilityCheck','NpcPlazaGuideCheck','ImpactEffectsCheck','ImpactAudioCheck',
                 'CameraCheck','HeroVitalsCheck','InteriorCheck','RailContract','FenceClimbCheck',
                 'TerritoryCheck','BirthdayScenarioCheck','LiveCutsceneCheck','GrishaHallCheck','HallMovesCheck','HeroCombatSmoke',
                 'EasterEggProgressCheck','EasterEggCheckpointCheck','ClinicConversationCheck','HatShopCheck',
                 'SchoolElephantCheck','ChalkCircleCheck','CanalFishermanCheck','TraversalCheck',
                 'NpcPhysicsCheck','StreetCrowdCheck','DistrictRoutes','AndroidReleaseCheck'):
        subprocess.run([jdk('java'),'-cp',str(tmp)+os.pathsep+str(jar),'ru.pearl.walk.'+test],cwd=root,check=True)
