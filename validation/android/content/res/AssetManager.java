package android.content.res;
public class AssetManager {
    public static final int ACCESS_STREAMING = 2;

    public java.io.InputStream open(String name) throws java.io.IOException {return new java.io.FileInputStream("app/src/main/assets/"+name);}
    public java.io.InputStream open(String name, int mode) throws java.io.IOException {return open(name);}
    public String[] list(String name) {
        String[] entries = new java.io.File("app/src/main/assets", name).list();
        return entries == null ? new String[0] : entries;
    }
}
