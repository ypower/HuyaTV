import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** JDK 17 Windows sandbox fallback: the official image builder with an actual write probe.
 * Files.isWritable reports false for the restricted token although creating files succeeds.
 * This changes no permissions and packages only into the explicitly supplied workspace path.
 */
public class PackageImage {
    private static void put(Map<String,Object> params,String field,Object value) throws Exception {
        Field f=Class.forName("jdk.jpackage.internal.StandardBundlerParam").getDeclaredField(field); f.setAccessible(true);
        Object parameter=f.get(null);
        Method id=Class.forName("jdk.jpackage.internal.BundlerParamInfo").getDeclaredMethod("getID"); id.setAccessible(true);
        params.put((String)id.invoke(parameter),value);
    }
    public static void main(String[] args) throws Exception {
        Path input=Path.of(args[0]).toAbsolutePath(), image=Path.of(args[1]).toAbsolutePath(), temp=Path.of(args[2]).toAbsolutePath();
        String version=args.length>4?args[4]:"0.1.0";
        Files.createDirectories(image); Files.createDirectories(temp);
        Path probe=Files.createTempFile(image,"write-probe-",".tmp"); Files.delete(probe);
        Map<String,Object> p=new HashMap<>();
        put(p,"SOURCE_DIR",input); put(p,"MAIN_JAR",Path.of("HuyaTV.jar")); put(p,"MAIN_CLASS","io.github.huyatv.desktop.MainKt");
        put(p,"NAME","HuyaTV"); put(p,"APP_NAME","HuyaTV"); put(p,"VERSION",version); put(p,"VENDOR","HuyaTV Preview");
        put(p,"DESCRIPTION","Huya TV Windows x64 preview"); put(p,"TEMP_ROOT",temp); put(p,"JAVA_OPTIONS",List.of("-Dfile.encoding=UTF-8","-Djava.net.useSystemProxies=true")); put(p,"ARGUMENTS",List.of());
        if(args.length>3) put(p,"ICON",Path.of(args[3]).toAbsolutePath());
        Class<?> builder=Class.forName("jdk.jpackage.internal.WindowsAppImageBuilder");
        Constructor<?> ctor=builder.getDeclaredConstructor(Path.class); ctor.setAccessible(true);
        builder.getMethod("prepareApplicationFiles",Map.class).invoke(ctor.newInstance(image),p);
        // An explicit complete classpath also supports independent rebuilds without manifest edits.
        List<String> config=new ArrayList<>(); config.add("[Application]");
        try(var files=Files.list(image.resolve("app"))) {
            files.filter(f->f.toString().endsWith(".jar")).sorted().forEach(f->config.add("app.classpath=$APPDIR\\"+f.getFileName()));
        }
        config.add("app.mainclass=io.github.huyatv.desktop.MainKt"); config.add(""); config.add("[JavaOptions]");
        config.add("java-options=-Djpackage.app-version="+version); config.add("java-options=-Dfile.encoding=UTF-8"); config.add("java-options=-Djava.net.useSystemProxies=true");
        Files.write(image.resolve("app/HuyaTV.cfg"),config);
        System.out.println("Official JDK Windows image builder completed: "+image);
    }
}
