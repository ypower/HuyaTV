import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

public class NativeEventEpochProbe {
    public static void main(String[] args) throws Exception {
        var worker=Executors.newSingleThreadExecutor();var frame=new JFrame("Media event epoch verification");var applied=new AtomicBoolean();
        var source=new StreamVariant("test","https://example.com/test.m3u8","原画",500000,"AL","hls",360,true,"test");
        var room=new RoomInfo("99","Epoch test","Tester","1",ContentKind.VOD,0,List.of(source),"99",500);NativePlayer[] player=new NativePlayer[1];DesktopPlaybackHistory[] history=new DesktopPlaybackHistory[1];
        try {
            SwingUtilities.invokeAndWait(()->{try {
                Theme.INSTANCE.install();player[0]=new NativePlayer(frame,room,new HuyaRepository(url->""),worker,()->Unit.INSTANCE,()->Unit.INSTANCE,()->Unit.INSTANCE,Path.of(args[0]));
                var saved=NativePlayer.class.getDeclaredField("history");saved.setAccessible(true);history[0]=(DesktopPlaybackHistory)saved.get(player[0]);history[0].save("99",64000,3600000);
                var post=NativePlayer.class.getDeclaredMethod("onUi",Function0.class);post.setAccessible(true);
                post.invoke(player[0],(Function0<Unit>)()->{applied.set(true);history[0].save("99",0,0);return Unit.INSTANCE;});
                var cancel=NativePlayer.class.getDeclaredMethod("cancelPending");cancel.setAccessible(true);cancel.invoke(player[0]);
            } catch(Exception e){throw new RuntimeException(e);}});
            SwingUtilities.invokeAndWait(()->{});
            if(applied.get())throw new IllegalStateException("An old queued media event committed after the source generation changed");
            if(history[0].position("99")!=64000)throw new IllegalStateException("An old finished event erased current VOD history");
            System.out.println("NATIVE_MEDIA_EVENTS stale_generation_rejected=true stale_finished_history_preserved=true");
        } finally {SwingUtilities.invokeAndWait(()->{if(player[0]!=null)player[0].close();frame.dispose();});worker.shutdownNow();}
    }
}
