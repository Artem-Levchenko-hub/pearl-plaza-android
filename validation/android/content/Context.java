package android.content;
public class Context {
    public android.content.res.AssetManager getAssets(){return new android.content.res.AssetManager();}
    public java.io.File getNoBackupFilesDir(){throw new UnsupportedOperationException("No Android storage in this test");}
}
