import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import java.awt.event.KeyEvent;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Focused real-VLC measurements. Public anonymous video only; never prints signed URLs. */
public class VodSeekProbe {
    static void sample(NativeParityProbe.WindowPlayer test,String stage,long target,int seconds) throws Exception {
        long start=System.nanoTime();
        for(int i=0;i<seconds*4;i++) {
            var status=test.component.mediaPlayer().status();
            System.out.println(stage+" elapsed_ms="+(System.nanoTime()-start)/1_000_000+" requested_ms="+target+
                " actual_ms="+status.time()+" length_ms="+status.length()+" seekable="+status.isSeekable()+
                " state="+status.state()+" pending_ms="+NativeParityProbe.field(test.player,"pendingPosition"));
            Thread.sleep(250);
        }
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("java.net.useSystemProxies","true");
        var dir=Path.of(args[1]).toAbsolutePath();Files.createDirectories(dir);
        var evidence=new ArrayList<String>();
        var executor=Executors.newFixedThreadPool(3);
        try(var session=new HuyaSession()) {
            var repo=new HuyaRepository(url->session.get(url));var room=repo.loadVideo(args[0]);
            var stream=AdaptivePolicy.INSTANCE.chooseInitial(room.getStreams(),0);
            var manifest=session.get(stream.getUrl());
            manifest.lines().filter(line->line.startsWith("#EXT-X-TARGETDURATION") || line.startsWith("#EXT-X-MEDIA-SEQUENCE") || line.startsWith("#EXT-X-PLAYLIST-TYPE")).forEach(System.out::println);
            var durations=manifest.lines().filter(line->line.startsWith("#EXTINF:")).mapToDouble(line->Double.parseDouble(line.substring(8).split(",")[0])).summaryStatistics();
            System.out.println("HLS_SEGMENTS count="+durations.getCount()+" max_seconds="+durations.getMax()+" total_seconds="+durations.getSum());
            evidence.add("hls_segments="+durations.getCount()+" max_segment_seconds="+durations.getMax()+" duration_seconds="+durations.getSum());
            long intendedPosition;
            try(var test=new NativeParityProbe.WindowPlayer(room,repo,executor,dir.resolve("state"))) {
                test.decoded();sample(test,"START",0,1);
                NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
                NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),10,"VOD did not pause");
                long before=test.component.mediaPlayer().status().time();
                NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,true);test.player.seekKey(KeyEvent.VK_RIGHT,true);test.player.seekKey(KeyEvent.VK_RIGHT,false);return null;});
                long paused=NativeParityProbe.seekAcknowledged(test,before+5_000,true,"PAUSED_SEEK");
                evidence.add("paused_seek_requested_ms="+(before+5_000)+" acknowledged_ms="+paused+" paused=true");
                NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
                NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().isPlaying() && test.component.mediaPlayer().status().time()>paused+1000,15,"Playback did not advance after paused seek");
                NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
                Thread.sleep(500);
                long position=test.component.mediaPlayer().status().time();
                intendedPosition=position;
                var variants=QualityOptions.INSTANCE.choices(room.getStreams());var variant=variants.get(variants.size()-1);
                var switchSource=NativePlayer.class.getDeclaredMethod("switchSource",StreamVariant.class);switchSource.setAccessible(true);
                NativeParityProbe.edt(()->{switchSource.invoke(test.player,variant);return null;});
                long qualityPosition=NativeParityProbe.seekAcknowledged(test,position,true,"PAUSED_QUALITY");
                evidence.add("paused_quality_requested_ms="+position+" acknowledged_ms="+qualityPosition+" paused=true");
                sample(test,"PAUSED_QUALITY_SETTLED",position,2);
            }
            long saved=new DesktopPlaybackHistory(dir.resolve("state/history.json")).position(room.getVideoId());
            System.out.println("SAVED requested_ms="+saved);
            NativeParityProbe.check(Math.abs(saved-intendedPosition)<=1500,"History lost the requested paused-quality position");
            evidence.add("persisted_ms="+saved+" intended_ms="+intendedPosition);
            try(var resumed=new NativeParityProbe.WindowPlayer(room,repo,executor,dir.resolve("state"))) {
                resumed.decoded();long restored=NativeParityProbe.seekAcknowledged(resumed,saved,false,"REOPEN");
                evidence.add("resume_requested_ms="+saved+" acknowledged_ms="+restored+" native_decode=true");
            }
        } finally {executor.shutdownNow();}
        evidence.add("real_account_modified=false all_windows_closed="+Arrays.stream(java.awt.Window.getWindows()).noneMatch(java.awt.Window::isVisible));
        Files.writeString(dir.resolve("report.txt"),String.join("\n",evidence));evidence.forEach(System.out::println);
        System.exit(0);
    }
}
