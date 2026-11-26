"""Measure the original photograph in its own pixels, then register it in the bake sheet."""
from pathlib import Path
import argparse
import json
import mediapipe as mp
import numpy as np
from PIL import Image
from scipy.spatial import Delaunay

sources = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('model', type=Path, help='Local MediaPipe Face Landmarker model bundle')
model = parser.parse_args().model.read_bytes()
options = mp.tasks.vision.FaceLandmarkerOptions(
    base_options=mp.tasks.BaseOptions(model_asset_buffer=model), num_faces=1,
    min_face_detection_confidence=.35, min_face_presence_confidence=.35)

def sample(filename, box, detector):
    im = Image.open(sources/filename).convert('RGB').crop(box)
    w,h=im.size
    im.thumbnail((1200,1200))
    if im.width<400:
        im=im.resize((im.width*3,im.height*3), Image.Resampling.BICUBIC)
    image=mp.Image(image_format=mp.ImageFormat.SRGB,data=np.asarray(im).copy())
    result=detector.detect(image)
    assert len(result.face_landmarks)==1, filename
    marks=np.array([[p.x*w+box[0],p.y*h+box[1],p.z*w] for p in result.face_landmarks[0]])
    return marks

with mp.tasks.vision.FaceLandmarker.create_from_options(options) as detector:
    real=sample('original-reference.png',(86,0,340,255),detector)
    donor=sample('turnaround.png',(0,150,655,1100),detector)

def eyes(points):
    return np.array([points[[33,133],:2].mean(axis=0),points[[362,263],:2].mean(axis=0)])

def similarity(a,b):
    va=a[1]-a[0]; vb=b[1]-b[0]
    scale=np.linalg.norm(vb)/np.linalg.norm(va)
    angle=np.arctan2(vb[1],vb[0])-np.arctan2(va[1],va[0])
    m=scale*np.array([[np.cos(angle),-np.sin(angle)],[np.sin(angle),np.cos(angle)]])
    t=b.mean(axis=0)-m@a.mean(axis=0)
    return m,t,scale

m,t,scale=similarity(eyes(real),eyes(donor))
target=np.c_[real[:,:2]@m.T+t,real[:,2]*scale]
boundary=np.array([(x,y) for y in (0,1149) for x in range(0,655,109)]
                  + [(x,y) for x in (0,654) for y in (190,380,570,760,950)])
triangles=Delaunay(np.vstack([target[:,:2],boundary])).simplices
payload={'source_image':'original-reference.png','donor_image':'turnaround.png',
         'units':'sheet pixels for target and donor, original crop file pixels for original; negative Z faces the camera',
         'original':real.round(4).tolist(),'donor':donor.round(4).tolist(),
         'target':target.round(4).tolist(),'original_to_target':np.c_[m,t].round(8).tolist(),
         'warp_boundary':boundary.tolist(),'warp_triangles':triangles.tolist()}
(sources/'face-landmarks.json').write_text(json.dumps(payload,separators=(',',':')),encoding='utf8')
