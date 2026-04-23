package br.com.petslivenow.storage;

import java.io.InputStream;
import java.util.List;

public interface VideoStorage {
    void init();
    // Agora recebe a duração vinda do frontend
    String saveVideo(InputStream videoStream, String duration);
    List<String> listVideos();
    InputStream getVideo(String filename);
    // Novo método para o botão da lixeira
    boolean deleteVideo(String filename);
}