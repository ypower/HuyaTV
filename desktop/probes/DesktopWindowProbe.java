import io.github.huyatv.desktop.*;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;

/** Verifies the actual application's first window fits the current monitor work area. */
public class DesktopWindowProbe {
    public static void main(String[] args)throws Exception {
        System.setProperty("huyatv.stateDir",args[0]);DesktopApp[] app=new DesktopApp[1];JFrame[] frame=new JFrame[1];Throwable[] failure=new Throwable[1];
        SwingUtilities.invokeAndWait(()->{try {
            Theme.INSTANCE.install();app[0]=new DesktopApp(new FavoritesStore(Path.of(args[0],"rooms.json"),false),false);app[0].show();
            var field=DesktopApp.class.getDeclaredField("frame");field.setAccessible(true);frame[0]=(JFrame)field.get(app[0]);
            var area=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();var bounds=frame[0].getBounds();
            if(!area.contains(bounds))throw new IllegalStateException("Initial window exceeds monitor work area: "+bounds+" available="+area);
            System.out.println("WINDOW_BOUNDS fits_work_area=true bounds="+bounds+" available="+area);
        }catch(Throwable error){failure[0]=error;}finally{if(app[0]!=null)app[0].close();if(frame[0]!=null)frame[0].dispose();}});
        if(failure[0]!=null){failure[0].printStackTrace();System.exit(1);}System.exit(0);
    }
}
