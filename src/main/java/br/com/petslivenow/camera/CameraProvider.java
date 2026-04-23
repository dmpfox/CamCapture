package br.com.petslivenow.camera;

import java.awt.image.BufferedImage;
import java.util.List;

public interface CameraProvider {
    void start();
    void stop();
    BufferedImage captureFrame();
    boolean isRunning();

    // ==========================================
    // NOVOS MÉTODOS: Gestão de Múltiplos Canais
    // ==========================================
    List<String> listarCamerasDisponiveis();
    boolean trocarCamera(String nomeCamera);
    String getNomeCameraAtual();
}