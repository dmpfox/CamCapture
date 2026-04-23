package br.com.petslivenow.infra;

import java.io.BufferedReader;
import java.io.InputStreamReader;

public class PortLiberator {

    /**
     * Inspeciona uma porta de rede TCP. Se estiver ocupada, caça o PID (Process ID)
     * e o extermina com privilégios de Administrador.
     */
    public void guaranteePortIsFree(int port) {
        System.out.println("\n[SOBERANIA] Inspecionando território na porta TCP " + port + "...");

        try {
            // 1. Roda o netstat do Windows para achar quem está ouvindo (LISTENING) na porta
            Process process = new ProcessBuilder("cmd.exe", "/c", "netstat -ano | findstr LISTENING | findstr :" + port).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            String line;
            String pid = null;

            while ((line = reader.readLine()) != null) {
                // A linha do netstat tem esse formato: TCP  0.0.0.0:80  0.0.0.0:0  LISTENING  1234
                // Precisamos garantir que é exatamente a porta solicitada e não uma porta como 8080
                if (line.contains(":" + port + " ")) {
                    String[] parts = line.trim().split("\\s+");
                    pid = parts[parts.length - 1]; // O PID é sempre a última coluna
                    break;
                }
            }

            // 2. Se achou um PID e não é o processo do sistema (PID 0), executa a aniquilação
            if (pid != null && !pid.equals("0")) {
                System.out.println("[SOBERANIA] ⚠️ Conflito crítico detectado! A porta " + port + " está sequestrada pelo PID: " + pid);
                System.out.println("[SOBERANIA] ⚔️ Executando ordem de aniquilação (TaskKill /F) no PID " + pid + "...");

                Process killProcess = new ProcessBuilder("cmd.exe", "/c", "taskkill /F /PID " + pid).start();
                int exitCode = killProcess.waitFor();

                if (exitCode == 0) {
                    System.out.println("[SOBERANIA] ✅ Processo invasor destruído com sucesso. Porta " + port + " retomada.");
                    Thread.sleep(1500); // Aguarda o Kernel do Windows limpar o socket da memória RAM
                } else {
                    System.out.println("[SOBERANIA] ❌ Falha ao tentar derrubar o processo. Código de erro: " + exitCode);
                }
            } else {
                System.out.println("[SOBERANIA] ✅ Território limpo. Porta " + port + " está 100% livre.");
            }
        } catch (Exception e) {
            System.err.println("[SOBERANIA] Erro na rotina de liberação de porta: " + e.getMessage());
        }
    }
}