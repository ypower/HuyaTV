import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.Unit;

/** Local native integration regression; no public room or account is contacted. */
public class RoomEndedProbe {
    static Object field(Object o,String n)throws Exception {var f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
    static void set(Object o,String n,Object v)throws Exception {var f=o.getClass().getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
    static void call(Object o,String n,Class<?>[] types,Object... args)throws Exception {var m=o.getClass().getDeclaredMethod(n,types);m.setAccessible(true);m.invoke(o,args);}
    public static void main(String[] args)throws Exception {
        boolean paid=args.length>2 && args[2].startsWith("pay");
        var worker=Executors.newSingleThreadExecutor();var requests=new AtomicInteger();var frame=new JFrame("Local ended-room regression");var p=new NativePlayer[1];
        var stream=new StreamVariant("local",Path.of(args[1]).toUri().toString(),"local",128000,"local","mp4",0,true,"local");
        var lower=new StreamVariant("lower",Path.of(args[1]).toUri().toString(),"lower",64000,"local","mp4",0,true,"lower");
        var room=new RoomInfo("99","Local fixture","fixture","99",ContentKind.LIVE,0,List.of(stream,lower),"",128);
        try {
            SwingUtilities.invokeAndWait(()->{Theme.INSTANCE.install();p[0]=new NativePlayer(frame,room,new HuyaRepository(url->{requests.incrementAndGet();return "{\"status\":200,\"data\":{"+(paid?"\"realLiveStatus\":\"ON\",\"isRoomPay\":true,\"roomPay\":{\"isRoomPay\":1},":"")+"\"liveStatus\":\"OFF\",\"profileInfo\":{\"nick\":\"fixture\",\"uid\":\"99\"},\"liveData\":{"+(paid?"\"isRoomPay\":1":"")+"}}}";},id->{throw new AssertionError("Availability must not request credentials");}),worker,()->Unit.INSTANCE,()->Unit.INSTANCE,()->Unit.INSTANCE,Path.of(args[0]));frame.add(p[0]);frame.setSize(640,480);frame.setVisible(true);});
            Thread.sleep(500);
            SwingUtilities.invokeAndWait(()->{try {
                if(args.length>2 && args[2].endsWith("tick")) {
                    ((javax.swing.Timer)field(p[0],"timer")).stop();
                    ((uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent)field(p[0],"component")).mediaPlayer().controls().stop();
                    long now=System.nanoTime()/1_000_000;
                    set(p[0],"hasOutput",true);set(p[0],"opened",now-11000);set(p[0],"cache",0f);
                    ((PlaybackCoordinator)field(p[0],"coordinator")).phaseChanged(PlaybackPhase.BUFFERING,now-2000);
                    call(field(p[0],"progress"),"reset",new Class[]{long.class,long.class},now-4000,0L);
                    call(p[0],"tick",new Class[]{});
                } else call(p[0],"recover",new Class[]{String.class,boolean.class,boolean.class,boolean.class,boolean.class},"fixture ended",false,false,true,true);
            }catch(Exception e){throw new RuntimeException(e);}});
            Thread.sleep(2200);
            SwingUtilities.invokeAndWait(()->{try {
                String prompt=((DesktopMessage)field(p[0],"message")).getText();
                if(requests.get()!=1 || !(paid?prompt.contains("观赛卡"):prompt.contains("直播已结束")) || (paid && prompt.contains("直播已结束")))throw new AssertionError("Ended LIVE must check profile and stop cached reopen; requests="+requests+" prompt="+prompt);
                var component=(uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent)field(p[0],"component");
                if(component.mediaPlayer().status().isPlaying())throw new AssertionError("Native playback continued after confirmed OFF");
                if(field(p[0],"recoveryTimer")!=null)throw new AssertionError("Recovery timer survived confirmed OFF");
                call(p[0],"recover",new Class[]{String.class,boolean.class,boolean.class,boolean.class,boolean.class},"late error",false,false,false,false);
                call(p[0],"switchSource",new Class[]{StreamVariant.class},stream);
                if(!((DesktopMessage)field(p[0],"message")).getText().equals(prompt))throw new AssertionError("Late error or quality selection cleared terminal prompt");
                System.out.println("ROOM_ENDED_NATIVE mode="+(args.length>2?args[2]:"cached")+" profile_only=true cached_reopen_blocked=true late_recovery_blocked=true manual_quality_blocked=true");
            }catch(Exception e){throw new RuntimeException(e);}});
        } finally {SwingUtilities.invokeAndWait(()->{if(p[0]!=null)p[0].close();frame.dispose();});worker.shutdownNow();}
    }
}
