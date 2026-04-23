package br.com.petslivenow.camera;

import com.github.sarxos.webcam.Webcam;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.stream.Collectors;

public class SarxosCameraImpl implements CameraProvider {
    private Webcam webcam;

    public SarxosCameraImpl() {
        System.setProperty("webcam.lock.disable", "true");
    }

    @Override
    public void start() {
        if (webcam == null) {
            webcam = Webcam.getDefault();
        }

        if (webcam == null) {
            throw new IllegalStateException("ERRO CRÍTICO: Nenhuma câmera física encontrada!");
        }

        webcam.setViewSize(new Dimension(640, 480));
        webcam.open();
        System.out.println("[CAMERA] Hardware de vídeo [ " + webcam.getName() + " ] inicializado!");
    }

    @Override
    public void stop() {
        if (webcam != null && webcam.isOpen()) {
            webcam.close();
            System.out.println("[CAMERA] Conexão com o hardware de vídeo desligada.");
        }
    }

    @Override
    public synchronized BufferedImage captureFrame() {
        if (webcam == null || !webcam.isOpen()) return null;
        return webcam.getImage();
    }

    @Override
    public boolean isRunning() {
        return webcam != null && webcam.isOpen();
    }

    @Override
    public List<String> listarCamerasDisponiveis() {
        return Webcam.getWebcams().stream()
                .map(Webcam::getName)
                .collect(Collectors.toList());
    }

    // =====================================================================
    // FIX DE ESTABILIDADE: Troca de hardware com Rollback Automático
    // =====================================================================
    @Override
    public synchronized boolean trocarCamera(String nomeCamera) {
        if (webcam != null && webcam.getName().equals(nomeCamera) && webcam.isOpen()) {
            return true;
        }

        Webcam novaCamera = Webcam.getWebcamByName(nomeCamera);
        if (novaCamera == null) {
            System.out.println("[CAMERA] Erro: Câmera não encontrada -> " + nomeCamera);
            return false;
        }

        System.out.println("[CAMERA] Solicitada troca de canal para: " + nomeCamera + "...");

        // Salva o estado da câmera atual antes de fazer a troca
        Webcam cameraAntiga = this.webcam;

        // 1. Desliga a atual
        if (cameraAntiga != null && cameraAntiga.isOpen()) {
            cameraAntiga.close();
        }

        // 2. Tenta ligar a nova de forma defensiva
        try {
            novaCamera.setViewSize(new Dimension(640, 480));
            novaCamera.open(); // É aqui que a câmera Virtual do OBS causa o Crash nativo

            this.webcam = novaCamera;
            System.out.println("[CAMERA] Canal trocado com sucesso!");
            return true;

        } catch (Exception e) {
            System.err.println("[CAMERA] ⚠️ FALHA AO ABRIR HARDWARE: " + e.getMessage());
            System.out.println("[CAMERA] 🔄 Iniciando ROLLBACK para a câmera anterior...");

            // 3. Rollback: Se deu erro, tenta religar a câmera velha
            if (cameraAntiga != null) {
                try {
                    cameraAntiga.open();
                    this.webcam = cameraAntiga;
                    System.out.println("[CAMERA] Rollback concluído. A câmera antiga voltou a transmitir.");
                } catch (Exception fatal) {
                    System.err.println("[CAMERA] ❌ FALHA CATASTRÓFICA DE ROLLBACK: O servidor ficou cego.");
                }
            }
            return false; // Retorna falso para a API web saber que não conseguiu trocar
        }
    }

    @Override
    public String getNomeCameraAtual() {
        return (webcam != null) ? webcam.getName() : "Nenhuma";
    }
}