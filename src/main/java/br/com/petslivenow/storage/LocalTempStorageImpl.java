package br.com.petslivenow.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class LocalTempStorageImpl implements VideoStorage {
    private final Path tempDir;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    public LocalTempStorageImpl() {
        // FIX DE PERSISTÊNCIA: Agora salva em um diretório absoluto imune às limpezas do Windows
        this.tempDir = Paths.get("C:\\PetsLiveNow\\records");
    }

    @Override
    public void init() {
        try {
            Files.createDirectories(tempDir);
            System.out.println("[STORAGE] Pasta de DVR permanente operando em: " + tempDir.toAbsolutePath());
            iniciarRotinaDeRetencao();
        } catch (IOException e) {
            throw new RuntimeException("Falha ao inicializar storage local", e);
        }
    }

    private void iniciarRotinaDeRetencao() {
        scheduler.scheduleAtFixedRate(() -> {
            System.out.println("[STORAGE-CRON] Iniciando varredura de retenção de disco...");
            long limiteTempo = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000); // Exclui apenas após 7 dias exatos

            try (Stream<Path> files = Files.list(tempDir)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".webm"))
                        .forEach(p -> {
                            try {
                                if (Files.getLastModifiedTime(p).toMillis() < limiteTempo) {
                                    Files.delete(p);
                                    System.out.println("[STORAGE-CRON] Expurgado vídeo antigo: " + p.getFileName());
                                }
                            } catch (IOException ignored) {}
                        });
            } catch (IOException e) {
                System.err.println("[STORAGE-CRON] Falha ao acessar diretório para limpeza.");
            }
        }, 1, 24, TimeUnit.HOURS);
    }

    @Override
    public String saveVideo(InputStream videoStream, String duration) {
        String duracaoFormatada = (duration != null && !duration.isEmpty()) ? duration : "0";
        String filename = "rec_" + System.currentTimeMillis() + "_" + duracaoFormatada + "s.webm";
        Path dest = tempDir.resolve(filename);

        try (InputStream is = videoStream) {
            Files.copy(is, dest, StandardCopyOption.REPLACE_EXISTING);
            return filename;
        } catch (IOException e) {
            throw new RuntimeException("Erro ao salvar vídeo", e);
        }
    }

    @Override
    public List<String> listVideos() {
        try (Stream<Path> stream = Files.list(tempDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".webm"))
                    .map(p -> p.getFileName().toString())
                    .collect(Collectors.toList());
        } catch (IOException e) {
            return List.of();
        }
    }

    @Override
    public InputStream getVideo(String filename) {
        Path file = tempDir.resolve(filename);
        try {
            return Files.newInputStream(file);
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public boolean deleteVideo(String filename) {
        try {
            return Files.deleteIfExists(tempDir.resolve(filename));
        } catch (IOException e) {
            return false;
        }
    }
}