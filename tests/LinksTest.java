package br.vitor.baixador;

/** Testes sem frameworks externos. Executar via ./testar.sh. */
public final class LinksTest {
    private static int checks;
    private static void verdadeiro(boolean v, String rotulo) {
        checks++;
        if (!v) throw new AssertionError(rotulo);
    }
    public static void main(String[] args) {
        verdadeiro("https://youtu.be/abc".equals(Links.extrair("Veja https://youtu.be/abc).")), "link compartilhado");
        verdadeiro(Links.extrair("texto sem link") == null, "sem link");
        verdadeiro(Links.extrair("https://") == null, "link inválido");
        verdadeiro(Links.ehSpotify("https://open.spotify.com/track/abc?si=123"), "spotify faixa");
        verdadeiro(Links.ehSpotify("https://spotify.link/x"), "spotify encurtado");
        verdadeiro(!Links.ehSpotify("https://fakespotify.com/track/x"), "domínio falso");
        verdadeiro(!Links.ehSpotify("https://notspotify.com/playlist/1"), "outro domínio");
        verdadeiro(Links.parecePlaylist("https://www.youtube.com/playlist?list=PLabc"), "playlist youtube");
        verdadeiro(Links.parecePlaylist("https://www.youtube.com/watch?v=abc&list=PLabc"), "vídeo em playlist youtube");
        verdadeiro(Links.parecePlaylist("https://soundcloud.com/teste/sets/minha-lista"), "coleção soundcloud");
        verdadeiro(Links.parecePlaylist("https://x.bandcamp.com/album/xyz"), "álbum bandcamp");
        verdadeiro(Links.parecePlaylist("https://open.spotify.com/playlist/xyz"), "spotify playlist");
        verdadeiro(!Links.parecePlaylist("https://www.youtube.com/watch?v=abc"), "vídeo isolado");
        verdadeiro(Links.porcentagem("[download]  42.9% of 4MiB at 1MiB/s") == 42, "progresso");
        verdadeiro(Links.porcentagem("[download]  100.0%") == 100, "progresso total");
        verdadeiro(Links.porcentagem("nada") == -1, "sem progresso");
        System.out.println("OK: " + checks + " verificações.");
    }
}
