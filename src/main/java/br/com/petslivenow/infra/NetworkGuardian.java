package br.com.petslivenow.infra;

import java.net.InetSocketAddress;
import java.net.Socket;

public class NetworkGuardian {

    /**
     * Trava a execução do sistema em um loop infinito até que consiga abrir
     * um socket TCP real com o Google (DNS) e com a API do Telegram.
     */
    public void aguardarConexaoEstavel() {
        System.out.println("\n[GUARDIAN] Iniciando validação de hardware e rede...");

        boolean internetOk = false;
        int tentativas = 1;

        while (!internetOk) {
            try {
                System.out.println("[GUARDIAN] Tentativa " + tentativas + ": Testando rota para a Internet (Google DNS e Telegram API)...");

                // Teste 1: Rota global (Ping no DNS do Google na porta 53)
                try (Socket socketGoogle = new Socket()) {
                    socketGoogle.connect(new InetSocketAddress("8.8.8.8", 53), 3000);
                }

                // Teste 2: Rota específica da nossa dependência (Telegram API na porta 443)
                try (Socket socketTelegram = new Socket()) {
                    socketTelegram.connect(new InetSocketAddress("api.telegram.org", 443), 3000);
                }

                // Se não tomou exception, a rede está de pé e navegando!
                internetOk = true;
                System.out.println("[GUARDIAN] ✅ Rede detectada e operando com sucesso!");

            } catch (Exception e) {
                System.out.println("[GUARDIAN] ⚠️ Sem rota para a internet ainda. O PC pode estar iniciando (Erro: " + e.getMessage() + ")");
                System.out.println("[GUARDIAN] Aguardando 5 segundos antes de tentar novamente...");

                try {
                    Thread.sleep(5000); // Dorme por 5 segundos e tenta de novo
                } catch (InterruptedException ignored) {}

                tentativas++;
            }
        }
    }
}