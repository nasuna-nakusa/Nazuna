package br.vitor.nasuna.fila;
import java.net.URI;
import java.util.Locale;
/** Validates and classifies user-supplied links; classification is not a stream extractor. */
public final class LinkResolver {
 public enum Kind { DIRECT_AUDIO, SPOTIFY_TRACK, SPOTIFY_ALBUM, SPOTIFY_PLAYLIST, YOUTUBE_MUSIC, YOUTUBE, SOUNDCLOUD, UNSUPPORTED }
 private LinkResolver(){}
 public static Kind classify(String value) {
  try {
   URI u=new URI(value.trim());
   if(!"https".equalsIgnoreCase(u.getScheme())||u.getUserInfo()!=null)return Kind.UNSUPPORTED;
   String h=u.getHost();if(h==null)return Kind.UNSUPPORTED;
   h=h.toLowerCase(Locale.ROOT);
   String p=u.getPath()==null?"":u.getPath().toLowerCase(Locale.ROOT);
   if(h.equals("open.spotify.com")){
    if(p.matches("/(intl-[a-z]{2}/)?track/[a-z0-9]+/?"))return Kind.SPOTIFY_TRACK;
    if(p.matches("/(intl-[a-z]{2}/)?album/[a-z0-9]+/?"))return Kind.SPOTIFY_ALBUM;
    if(p.matches("/(intl-[a-z]{2}/)?playlist/[a-z0-9]+/?"))return Kind.SPOTIFY_PLAYLIST;
   }
   if(h.equals("music.youtube.com"))return Kind.YOUTUBE_MUSIC;
   if(h.equals("youtube.com")||h.equals("www.youtube.com")||h.equals("youtu.be"))return Kind.YOUTUBE;
   if(h.equals("soundcloud.com")||h.equals("www.soundcloud.com"))return Kind.SOUNDCLOUD;
   if(p.matches(".*\\.(mp3|m4a|ogg|opus|flac|wav|aac)"))return Kind.DIRECT_AUDIO;
   return Kind.UNSUPPORTED;
  }catch(Exception e){return Kind.UNSUPPORTED;}
 }
}