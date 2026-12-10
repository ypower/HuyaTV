import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import kotlin.Unit;

public class NativeFullscreenProbe {
    public static void main(String[] args) throws Exception {
        var worker=Executors.newSingleThreadExecutor();var frame=new JFrame("Fullscreen verification");
        var source=new StreamVariant("test","https://example.com/test.m3u8","原画",500000,"AL","hls",360,true,"test");
        var room=new RoomInfo("1","Fullscreen test","Tester","1",ContentKind.LIVE,0,List.of(source),"",500);
        NativePlayer[] player=new NativePlayer[1];
        try {
            SwingUtilities.invokeAndWait(()->{Theme.INSTANCE.install();frame.setSize(1000,700);player[0]=new NativePlayer(frame,room,new HuyaRepository(url->""),worker,()->Unit.INSTANCE,()->Unit.INSTANCE,()->Unit.INSTANCE,Path.of(args[0]));frame.setContentPane(player[0]);frame.setVisible(true);player[0].toggleFullscreen();});
            Thread.sleep(700);
            var hwnd=new HWND(Native.getWindowPointer(frame));int style=User32.INSTANCE.GetWindowLong(hwnd,-16);
            if((style & 0x00c00000)!=0)throw new IllegalStateException("Fullscreen still has the Windows caption bar");
            System.out.println("NATIVE_FULLSCREEN caption_removed=true");
        } finally {SwingUtilities.invokeAndWait(()->{if(player[0]!=null)player[0].close();frame.dispose();});worker.shutdownNow();}
    }
}
