package br.com.petslivenow;

import br.com.petslivenow.camera.CameraProvider;
import br.com.petslivenow.camera.SarxosCameraImpl;
import br.com.petslivenow.infra.NetworkGuardian;
import br.com.petslivenow.infra.NgrokService;
import br.com.petslivenow.infra.PortLiberator;
import br.com.petslivenow.infra.TelegramNotifier;
import br.com.petslivenow.storage.LocalTempStorageImpl;
import br.com.petslivenow.storage.VideoStorage;
import br.com.petslivenow.web.AppServer;

public class Main {
    public static void main(String[] args) {

        System.out.println("=================================================");
        System.out.println("   🚀 INICIANDO PETS LIVE NOW (MODO SOBERANO)");
        System.out.println("=================================================");

        // 1. Garantia de Portas TCP (Derruba invasores antes de tudo)
        PortLiberator portLiberator = new PortLiberator();
        portLiberator.guaranteePortIsFree(80);
        portLiberator.guaranteePortIsFree(443);

        // 2. Sentinela de Rede (TRAVA A EXECUÇÃO ATÉ O ROTEADOR DAR INTERNET)
        // Isso impede que o Ngrok ou o Telegram crashem por iniciar muito rápido junto com o Windows.
        NetworkGuardian guardian = new NetworkGuardian();
        guardian.aguardarConexaoEstavel();

        // =========================================================
        // A PARTIR DAQUI, TEMOS GARANTIA DE PORTA LIVRE E INTERNET
        // =========================================================

        // 3. Reset e Configuração da Infraestrutura Nuvem (Ngrok)
        NgrokService ngrok = new NgrokService("3CjOMSvTTSDVPk4tC1h67PxABPp_85T22vEVGuGGqUbGCt3P5");
        ngrok.performHardReset();

        // 4. Inicialização dos Serviços Base (Disco e Hardware de Vídeo)
        VideoStorage storage = new LocalTempStorageImpl();
        storage.init();

        CameraProvider camera = new SarxosCameraImpl();
        camera.start();

        // 5. Levanta o Servidor Web Javalin
        AppServer server = new AppServer(camera, storage);
        server.start();

        // 6. Notificação final de disponibilidade
        System.out.println("\n[SISTEMA] Servidor web operando com soberania. Acordando o bot do Telegram...");
        String linkPublico = ngrok.obterLinkPublico();

        TelegramNotifier telegram = new TelegramNotifier(
                "8746840431:AAElpqI1uXdxqVyDXBbcbVwb5pGy79x-6HE",
                "1672398306"
        );
        telegram.notificarStartup(linkPublico);

        // 7. Limpeza Segura (Graceful Shutdown) caso o processo seja morto pelo SCM do Windows
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\n[SISTEMA] Sinal de parada recebido do Windows. Iniciando encerramento seguro...");
            server.stop();
            camera.stop();
            System.out.println("[SISTEMA] Processo encerrado. Recursos de hardware devolvidos ao SO.");
        }));
    }
}