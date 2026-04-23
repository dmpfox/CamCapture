package br.com.petslivenow.infra;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NgrokService {

    private final String apiKey;
    // Defina o caminho exato onde o ngrok.exe vai morar no servidor
    private final String ngrokPath = "C:\\PetsLiveNow\\ngrok.exe";

    public NgrokService(String apiKey) {
        this.apiKey = apiKey;
    }

    public void performHardReset() {
        System.out.println("[INFRA] Realizando Hard Reset no Ngrok...");
        try {
            // 1. Tenta parar educadamente usando o caminho absoluto
            new ProcessBuilder("cmd.exe", "/c", ngrokPath + " service stop").start().waitFor();

            // 2. Mata o processo zumbi (taskkill é nativo do Windows)
            new ProcessBuilder("cmd.exe", "/c", "taskkill /f /im ngrok.exe /t").start().waitFor();
            Thread.sleep(500);

            // 3. Inicia o serviço usando o caminho absoluto
            int exitCode = new ProcessBuilder("cmd.exe", "/c", ngrokPath + " service start").start().waitFor();

            if (exitCode == 0) {
                System.out.println("[INFRA] Ngrok reiniciado com sucesso!");
            } else {
                System.out.println("[INFRA] Erro: O start retornou código " + exitCode + ". Verifique se o CMD tem permissão de Admin e se o ngrok.exe está na pasta C:\\PetsLiveNow");
            }
        } catch (Exception e) {
            System.err.println("[INFRA] Erro crítico ao resetar Ngrok: " + e.getMessage());
        }
    }

    public String obterLinkPublico() {
        System.out.println("[NGROK] Buscando link público na API da Nuvem...");
        try {
            Thread.sleep(3000);

            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.ngrok.com/endpoints"))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Ngrok-Version", "2")
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            Matcher matcher = Pattern.compile("\"public_url\":\"(https://[^\"]+)\"").matcher(response.body());

            if (matcher.find()) {
                return matcher.group(1).replace("\\/", "/");
            }
        } catch (Exception e) {
            System.out.println("[NGROK NUVEM] Erro crítico ao acessar API: " + e.getMessage());
        }
        return "_Link não detectado na nuvem_";
    }
}