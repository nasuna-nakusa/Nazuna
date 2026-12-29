package br.vitor.nasuna.fila;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class AuthorizedVideoTest {
  @Test public void canonicalizesSingleVideo() {
    assertEquals("https://www.youtube.com/watch?v=B4BRNscYn3Y", AuthorizedVideoLink.canonical("https://youtu.be/B4BRNscYn3Y?is=KdkZkHesYAsx3JSx"));
    assertEquals("https://www.youtube.com/watch?v=B4BRNscYn3Y", AuthorizedVideoLink.canonical("https://www.youtube.com/shorts/B4BRNscYn3Y"));
  }
  @Test public void rejectsOtherHostsAndBadUrls() {
    for(String s: new String[]{"http://youtu.be/B4BRNscYn3Y","https://youtu.be.evil.test/B4BRNscYn3Y","https://u@youtu.be/B4BRNscYn3Y","https://youtu.be:444/B4BRNscYn3Y","https://youtu.be/abc","https://www.youtube.com/playlist?list=abcd","https://www.youtube.com/watch?v=B4BRNscYn3Y&v=AAAAAAAAAAA"})
      assertNull(s, AuthorizedVideoLink.canonical(s));
  }
  @Test public void requiresAuthorizationAndValidFormat() {
    String s="https://www.youtube.com/watch?v=B4BRNscYn3Y";
    assertFalse(AuthorizedVideoLink.allowed(s,"mp3",false));
    assertFalse(AuthorizedVideoLink.allowed(s,"exe",true));
    assertTrue(AuthorizedVideoLink.allowed(s,"mp4",true));
    assertFalse(QueueStore.isDownloadableUrl(s));
  }
  @Test public void previewSeparatesFormatsAndKeepsCase() {
    Map<String,Object> p=Resolver.resolveSync("https://youtu.be/B4BRNscYn3Y");
    assertEquals("youtube_authorized",p.get("kind"));
    List<?> tracks=(List<?>)p.get("tracks");
    assertEquals(2,tracks.size());
    assertEquals("mp4",((Map<?,?>)tracks.get(0)).get("requestedFormat"));
    assertEquals("mp3",((Map<?,?>)tracks.get(1)).get("requestedFormat"));
    assertNotEquals(AuthorizedVideoLink.identity("https://youtu.be/B4BRNscYn3Y","mp3"),AuthorizedVideoLink.identity("https://youtu.be/B4BRNscYn3Y","mp4"));
  }
  @Test public void persistsFormat() {
    QueueItem q=new QueueItem(); q.requestedFormat="mp4";
    assertEquals("mp4",QueueItem.fromMap(q.toMap()).requestedFormat);
    assertEquals("",QueueItem.fromMap(new HashMap<>()).requestedFormat);
  }
}
