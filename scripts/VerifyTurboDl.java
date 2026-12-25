import java.nio.file.Path;

/** Load each packaged DLL by absolute path in dependency order, independent of the host PATH. */
class VerifyTurboDl {
    public static void main(String[] args) {
        for (String dll : new String[] {
            "avutil-61.dll", "avcodec-63.dll", "avformat-63.dll",
            "libtorrent-rasterbar.dll", "libcurl-x64.dll", "turbodl_engine.dll"
        }) {
            System.load(Path.of(dll).toAbsolutePath().toString());
        }
    }
}
