package ru.pearl.walk;

/** Terrain profile shared with the OSM embankment bake in tools/embankment.py. */
final class GroundRelief {
    private static float unit(float v){return Math.max(0,Math.min(1,v));}
    static float height(float x,float z){
        if(z<=158 || z>=362.66f || x<=-81.915f || x>=-16.647f) return 0;
        float across=Math.min(unit((x+81.915f)/9.497f),unit((-16.647f-x)/9.100f));
        if(z>=360.24f) across=(float)Math.floor(across*17+1e-6f)/17;
        float lower=unit((361.314f-z)/10.562f);
        float centre=Math.min(unit((x+72.418f)/15.8f),unit((-25.747f-x)/15.8f));
        if(x>=-56.61f && x<=-41.55f) lower=(float)Math.floor(lower*15+1e-6f)/15;
        // Locally widen the foot of the stairs into the flat Matisov pier.
        if(z>340 && z<358.1f){
            float blend=Math.min(1f,Math.min((z-340f)/5.8f,(358.1f-z)/7.3f));
            float apron=unit(Math.min((x+72.418f)/12.38f,(-25.747f-x)/11.55f));
            centre+=(apron-centre)*blend;
        }
        float stairs=-1.70f*across-1.95f*lower*centre;
        float grassBank=Math.min(unit((x+81.915f)/22.8f),unit((-16.647f-x)/22.1f));
        float blend=unit((341f-z)/20f);
        return (stairs*(1-blend)-3.79f*grassBank*blend)*unit((z-158)/12);
    }
}
