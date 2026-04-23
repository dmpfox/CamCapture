package br.com.petslivenow.infra;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class TelegramNotifier {

    private final String botToken;
    private final String chatId;

    // Injeção de dependência dos tokens via construtor
    public TelegramNotifier(String botToken, String chatId) {
        this.botToken = botToken;
        this.chatId = chatId;
    }

    public void notificarStartup(String linkAcesso) {
        String mensagem = "🚀 *Pets Live Now*\nServiço iniciado com sucesso!\n\n🔗 *Acesso Externo:*\n" + linkAcesso;

        try {
            String textoFormatado = URLEncoder.encode(mensagem, StandardCharsets.UTF_8);

            String urlString = "https://api.telegram.org/bot" + botToken +
                    "/sendMessage?chat_id=" + chatId +
                    "&parse_mode=Markdown&text=" + textoFormatado;

            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(urlString))
                    .GET()
                    .build();

            client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenAccept(response -> {
                        if (response.statusCode() == 200) {
                            System.out.println("[TELEGRAM] Notificação enviada com sucesso!");
                        } else {
                            System.out.println("[TELEGRAM] Falha ao notificar. Código: " + response.statusCode());
                        }
                    });

        } catch (Exception e) {
            System.err.println("[TELEGRAM] Erro de rede ao tentar notificar: " + e.getMessage());
        }
    }
}