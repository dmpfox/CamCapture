package br.com.petslivenow.web;

import br.com.petslivenow.camera.CameraProvider;
import br.com.petslivenow.storage.VideoStorage;
import io.javalin.Javalin;
import io.javalin.community.ssl.SSLPlugin;
import io.javalin.http.UnauthorizedResponse;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import java.lang.management.ManagementFactory;
import com.sun.management.OperatingSystemMXBean;

public class AppServer {
    private final CameraProvider camera;
    private final VideoStorage storage;
    private Javalin app;
    private volatile boolean streaming = true;

    private volatile byte[] ultimoFrameEmBytes = new byte[0];

    public AppServer(CameraProvider camera, VideoStorage storage) {
        this.camera = camera;
        this.storage = storage;
    }

    public void start() {
        SSLPlugin sslPlugin = new SSLPlugin(conf -> {
            conf.keystoreFromPath("C:\\PetsLiveNow\\keystore.p12", "Fl@mengo1984");
            conf.securePort = 443;
            conf.insecurePort = 80;
            conf.sniHostCheck = false;
            conf.host = "0.0.0.0";
            conf.http2 = false;
        });

        app = Javalin.create(config -> config.plugins.register(sslPlugin)).start();
        setupSecurity();
        iniciarThreadProdutoraDeVideo();
        setupRoutes();
    }

    public void stop() {
        streaming = false;
        if (app != null) app.stop();
    }

    private void iniciarThreadProdutoraDeVideo() {
        ImageIO.setUseCache(false);

        Thread produtor = new Thread(() -> {
            ByteArrayOutputStream bufferReutilizavel = new ByteArrayOutputStream(640 * 480);
            while (streaming) {
                try {
                    if (camera.isRunning()) {
                        var image = camera.captureFrame();
                        if (image != null) {
                            bufferReutilizavel.reset();
                            ImageIO.write(image, "JPG", bufferReutilizavel);
                            ultimoFrameEmBytes = bufferReutilizavel.toByteArray();
                        }
                    }
                    Thread.sleep(50);
                } catch (Exception e) {}
            }
        });
        produtor.setDaemon(true);
        produtor.start();
    }

    private void setupSecurity() {
        app.before(ctx -> {
            var creds = ctx.basicAuthCredentials();
            if (creds == null || !"admin".equals(creds.getUsername()) || !"Seguranca@2026".equals(creds.getPassword())) {
                ctx.header("WWW-Authenticate", "Basic realm=\"Area Restrita - Camera\"");
                throw new UnauthorizedResponse("Acesso Negado.");
            }
        });
    }

    private String escapeJson(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private void setupRoutes() {
        app.get("/", ctx -> {
            ctx.contentType("text/html; charset=UTF-8");
            ctx.html(getHtmlFrontEnd());
        });

        app.get("/video_feed", ctx -> {
            ctx.contentType("multipart/x-mixed-replace; boundary=frame");
            OutputStream out = ctx.res().getOutputStream();
            try {
                while (streaming) {
                    byte[] frameAtual = ultimoFrameEmBytes;
                    if (frameAtual.length > 0) {
                        out.write(("--frame\r\nContent-Type: image/jpeg\r\n\r\n").getBytes());
                        out.write(frameAtual);
                        out.write(("\r\n").getBytes());
                        out.flush();
                    }
                    Thread.sleep(50);
                }
            } catch (Exception ignored) {}
        });

        app.get("/api/explorer/drives", ctx -> {
            File[] roots = File.listRoots();
            StringBuilder json = new StringBuilder("[");
            for (int i = 0; i < roots.length; i++) {
                json.append("\"").append(escapeJson(roots[i].getAbsolutePath())).append("\"");
                if (i < roots.length - 1) json.append(",");
            }
            json.append("]");
            ctx.contentType("application/json").result(json.toString());
        });

        app.get("/api/explorer/list", ctx -> {
            String dirParam = ctx.queryParam("dir");
            if (dirParam == null || dirParam.isEmpty()) dirParam = "C:\\";

            File dir = new File(dirParam);
            StringBuilder json = new StringBuilder("[");
            SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy HH:mm");

            if (dir.exists() && dir.isDirectory()) {
                File[] files = dir.listFiles();
                if (files != null) {
                    Arrays.sort(files, (f1, f2) -> {
                        if (f1.isDirectory() && !f2.isDirectory()) return -1;
                        if (!f1.isDirectory() && f2.isDirectory()) return 1;
                        return f1.getName().compareToIgnoreCase(f2.getName());
                    });

                    boolean first = true;
                    for (File f : files) {
                        boolean isJpg = f.getName().toLowerCase().endsWith(".jpg") || f.getName().toLowerCase().endsWith(".jpeg");
                        if (f.isDirectory() || isJpg) {
                            if (!first) json.append(",");
                            json.append("{")
                                    .append("\"name\":\"").append(escapeJson(f.getName())).append("\",")
                                    .append("\"path\":\"").append(escapeJson(f.getAbsolutePath())).append("\",")
                                    .append("\"isDir\":").append(f.isDirectory()).append(",")
                                    .append("\"size\":\"").append(f.isDirectory() ? "-" : (f.length() / 1024) + " KB").append("\",")
                                    .append("\"date\":\"").append(sdf.format(new Date(f.lastModified()))).append("\"")
                                    .append("}");
                            first = false;
                        }
                    }
                }
            }
            json.append("]");
            ctx.contentType("application/json").result(json.toString());
        });

        app.get("/api/explorer/preview", ctx -> {
            String path = ctx.queryParam("path");
            File img = new File(path != null ? path : "");
            if (img.exists() && img.isFile()) {
                ctx.contentType("image/jpeg");
                ctx.result(Files.newInputStream(img.toPath()));
            } else {
                ctx.status(404).result("Imagem não encontrada");
            }
        });

        app.get("/api/explorer/download_zip", ctx -> {
            String filesParam = ctx.queryParam("files");
            if (filesParam == null || filesParam.isEmpty()) {
                ctx.status(400).result("Nenhum arquivo selecionado.");
                return;
            }

            String[] paths = filesParam.split("\\|");
            ctx.contentType("application/zip");
            ctx.header("Content-Disposition", "attachment; filename=imagens_pets_livenow.zip");

            try (ZipOutputStream zos = new ZipOutputStream(ctx.res().getOutputStream())) {
                for (String p : paths) {
                    File f = new File(p);
                    if (f.exists() && f.isFile()) {
                        zos.putNextEntry(new ZipEntry(f.getName()));
                        Files.copy(f.toPath(), zos);
                        zos.closeEntry();
                    }
                }
            } catch (Exception e) {}
        });

        app.get("/api/cameras", ctx -> {
            String atual = camera.getNomeCameraAtual();
            List<String> cams = camera.listarCamerasDisponiveis();
            StringBuilder sb = new StringBuilder();
            for(int i=0; i<cams.size(); i++){
                sb.append("\"").append(escapeJson(cams.get(i))).append("\"");
                if(i < cams.size()-1) sb.append(",");
            }
            ctx.contentType("application/json");
            ctx.result("{\"atual\": \"" + escapeJson(atual) + "\", \"disponiveis\": [" + sb.toString() + "]}");
        });

        app.post("/api/cameras/switch", ctx -> {
            String nomeDesejado = ctx.formParam("cameraName");
            if (camera.trocarCamera(nomeDesejado)) ctx.status(200).result("OK");
            else ctx.status(400).result("Erro");
        });

        app.post("/api/recordings", ctx -> {
            var file = ctx.uploadedFile("video");
            String duracao = ctx.formParam("duration");
            if (file != null) {
                storage.saveVideo(file.content(), duracao);
                ctx.status(200).result("OK");
            }
        });

        app.get("/api/recordings", ctx -> ctx.result(String.join(",", storage.listVideos())));

        app.get("/api/recordings/{filename}", ctx -> {
            var stream = storage.getVideo(ctx.pathParam("filename"));
            if (stream != null) { ctx.contentType("video/webm"); ctx.result(stream); }
            else ctx.status(404).result("Não encontrado");
        });

        app.delete("/api/recordings/{filename}", ctx -> {
            if (storage.deleteVideo(ctx.pathParam("filename"))) ctx.status(200).result("OK");
            else ctx.status(404).result("Erro");
        });

        // ==========================================
        // FIX BUG 2: Tratamento do "NaN" na CPU
        // ==========================================
        app.get("/api/health", ctx -> {
            OperatingSystemMXBean osBean = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
            Runtime runtime = Runtime.getRuntime();

            double cpuProc = osBean.getProcessCpuLoad() * 100;
            if (Double.isNaN(cpuProc) || cpuProc < 0) cpuProc = 0.0;

            double cpuSys = osBean.getCpuLoad() * 100;
            if (Double.isNaN(cpuSys) || cpuSys < 0) cpuSys = 0.0;

            long ramJvmUsadaMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
            long ramSysTotalGb = osBean.getTotalMemorySize() / (1024 * 1024 * 1024);
            long ramSysLivreGb = osBean.getFreeMemorySize() / (1024 * 1024 * 1024);

            String json = String.format(Locale.US, "{\"cpu_proc\":%.1f, \"cpu_sys\":%.1f, \"ram_jvm\":%d, \"ram_sys_total\":%d, \"ram_sys_livre\":%d}",
                    cpuProc, cpuSys, ramJvmUsadaMb, ramSysTotalGb, ramSysLivreGb);

            ctx.contentType("application/json").result(json);
        });
    }

    private String getHtmlFrontEnd() {
        return """
            <!DOCTYPE html>
            <html lang="pt-BR">
                <head>
                    <meta charset="UTF-8">
                    <title>Pets Live Now - C2 Admin</title>
                    <style>
                        body { text-align: center; background-color: #1a1a1a; color: #00ff00; font-family: monospace; margin: 0; padding: 20px;}
                        img, video { border: 2px solid #00ff00; border-radius: 8px; max-width: 100%; }
                        .btn { background: #00ff00; color: #1a1a1a; padding: 10px 20px; border: none; cursor: pointer; font-weight: bold; font-family: monospace; margin: 5px; border-radius: 5px; }
                        .btn:hover { background: #33ff33; }
                        .btn-stop { background: #ff0000; color: white; }
                        
                        .nav-tabs { display: flex; justify-content: center; gap: 20px; margin-bottom: 20px; border-bottom: 2px solid #333; padding-bottom: 10px;}
                        .tab-btn { background: #333; color: #aaa; padding: 10px 30px; font-size: 1.2em; border: none; cursor: pointer; border-radius: 5px 5px 0 0;}
                        .tab-btn.active { background: #00ff00; color: #1a1a1a; font-weight: bold;}
                        
                        .container { display: flex; justify-content: center; gap: 20px; flex-wrap: wrap;}
                        .box { border: 1px solid #333; padding: 15px; border-radius: 8px; min-width: 350px; background: #0f0f0f;}
                        
                        .health-panel { display: flex; justify-content: space-around; background: #222; padding: 10px; border-radius: 8px; margin-bottom: 20px; border: 1px solid #444;}
                        .health-metric { display: flex; flex-direction: column; font-size: 0.9em; }
                        .health-label { color: #aaa; font-size: 0.8em; margin-bottom: 5px;}
                        .health-value { font-weight: bold; font-size: 1.2em; color: #00ff00;}
                        .critical { color: #ff0000; }
                        
                        .explorer-container { display: grid; grid-template-columns: 2fr 1fr 1fr; gap: 15px; text-align: left; margin-top: 10px;}
                        .explorer-col { background: #111; border: 1px solid #444; border-radius: 8px; padding: 15px; height: 600px; overflow-y: auto;}
                        .explorer-col h3 { margin-top: 0; color: #fff; border-bottom: 1px dashed #333; padding-bottom: 10px; font-size: 1.1em;}
                        
                        .file-list { list-style: none; padding: 0; margin: 0; }
                        .file-item { display: flex; justify-content: space-between; align-items: center; padding: 8px; border-bottom: 1px solid #222; cursor: pointer; transition: 0.2s;}
                        .file-item:hover { background: #2a2a2a; }
                        .file-info { display: flex; flex-direction: column; width: 70%;}
                        .file-name { font-weight: bold; font-size: 0.95em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;}
                        .file-meta { font-size: 0.75em; color: #888; margin-top: 4px;}
                        .file-btn-add { background: #00ff00; color: #000; border: none; border-radius: 4px; padding: 4px 8px; cursor: pointer; font-weight: bold;}
                        .is-dir { color: #ffaa00; font-weight: bold;}
                        
                        #cart-list { list-style: none; padding: 0; }
                        #cart-list li { padding: 5px; border-bottom: 1px solid #333; font-size: 0.8em; color: #ccc; display: flex; justify-content: space-between;}
                        .btn-remove-cart { background: transparent; color: #ff0000; border: none; cursor: pointer;}
                        
                        #preview-img { max-width: 100%; border: 1px solid #333; border-radius: 4px; display: none; margin-top: 10px;}
                        
                        .explorer-controls { display: flex; gap: 10px; margin-bottom: 15px; align-items: center;}
                        .explorer-controls select { background: #222; color: #0f0; padding: 5px; border: 1px solid #0f0; border-radius: 4px;}
                        .explorer-controls button { background: #333; color: #fff; border: none; padding: 6px 12px; cursor: pointer; border-radius: 4px;}
                        .current-path { font-size: 0.8em; color: #aaa; margin-bottom: 15px; word-break: break-all;}
                        
                        .pagination-container { margin-top: 15px; display: flex; flex-direction: column; gap: 10px; align-items: center; border-top: 1px solid #333; padding-top: 10px;}
                        .page-controls { display: flex; gap: 15px; align-items: center;}
                        .page-btn { background: #333; color: #00ff00; border: 1px solid #00ff00; padding: 5px 15px; cursor: pointer;}
                        .page-btn:disabled { color: #555; border-color: #555; cursor: not-allowed; }
                        
                        .date-filter-box { background: #1a1a1a; padding: 10px; border-radius: 5px; margin-bottom: 15px; border: 1px dashed #444; }
                        .date-filter-box input { background: #222; color: #0f0; border: 1px solid #0f0; padding: 5px; border-radius: 4px; font-family: monospace;}
                        
                    </style>
                </head>
                <body>
                    <h1>[ ADMIN CONSOLE - PETS LIVE NOW ]</h1>
                    
                    <div class="health-panel">
                        <div class="health-metric"><span class="health-label">💻 CPU Servidor</span><span class="health-value" id="val-cpu-sys">--%</span></div>
                        <div class="health-metric"><span class="health-label">⚙️ CPU Processo</span><span class="health-value" id="val-cpu-proc">--%</span></div>
                        <div class="health-metric"><span class="health-label">🧠 RAM Alocada</span><span class="health-value" id="val-ram-jvm">-- MB</span></div>
                        <div class="health-metric"><span class="health-label">📊 Memória Livre</span><span class="health-value" id="val-ram-sys">-- GB</span></div>
                    </div>
                    
                    <div class="nav-tabs">
                        <button class="tab-btn active" id="tabBtnCamera" onclick="switchTab('camera')">📹 Monitoramento (Câmera)</button>
                        <button class="tab-btn" id="tabBtnExplorer" onclick="switchTab('explorer')">📁 Arquivos Locais (*.jpg)</button>
                    </div>
                    
                    <div id="view-camera" class="container">
                        <div class="box">
                            <h3>🔴 Ao Vivo</h3>
                            <div style="margin-bottom: 10px;">
                                <select id="select-camera" onchange="trocarCanal(this.value)" style="background:#222;color:#0f0;padding:5px;width:80%;">
                                    <option value="">Carregando canais...</option>
                                </select>
                            </div>
                            <img id="video-feed" src="/video_feed" crossorigin="anonymous">
                            <canvas id="canvas-feed" width="640" height="480" style="display:none;"></canvas>
                            <br>
                            <button id="btn-gravar" class="btn" onclick="iniciarGravacao()">⏺ Iniciar Gravação</button>
                            <button id="btn-parar" class="btn btn-stop" onclick="pararGravacao()" style="display:none;">⏹ Parar e Salvar</button>
                        </div>

                        <div class="box">
                            <h3>📼 Arquivo (Playback)</h3>
                            
                            <div class="date-filter-box">
                                <label>📅 Buscar por Dia: </label>
                                <input type="date" id="filtro-data" onchange="aplicarFiltroCalendario()">
                                <button onclick="limparFiltroCalendario()" class="btn" style="padding: 4px 8px; font-size: 0.8em;">Limpar</button>
                            </div>
                            
                            <video id="player" width="100%" style="max-height: 250px;" controls></video>
                            <ul id="lista-gravacoes" style="list-style:none; padding:0; text-align:left;"></ul>
                            <div class="pagination-container">
                                <div class="page-controls">
                                    <button id="btn-prev" class="page-btn" onclick="mudarPagina(-1)" disabled>◀</button>
                                    <span id="info-pagina">Pág 1</span>
                                    <button id="btn-next" class="page-btn" onclick="mudarPagina(1)" disabled>▶</button>
                                </div>
                                <div>Exibir: 
                                    <select id="select-tamanho" onchange="alterarTamanhoPagina()" style="background:#222;color:#0f0;">
                                        <option value="10" selected>10</option>
                                        <option value="20">20</option>
                                        <option value="50">50</option>
                                    </select>
                                </div>
                            </div>
                        </div>
                    </div>

                    <div id="view-explorer" class="explorer-container" style="display:none;">
                        <div class="explorer-col">
                            <h3>🔍 Buscar Imagens</h3>
                            <div class="explorer-controls">
                                <label>Drive:</label>
                                <select id="drive-select" onchange="carregarDiretorio(this.value)"></select>
                                <button onclick="subirDiretorio()">⬆️ Voltar Nível</button>
                            </div>
                            <div class="current-path" id="current-path-label">C:\\</div>
                            <ul class="file-list" id="explorer-list"></ul>
                            <div class="pagination-container">
                                <div class="page-controls">
                                    <button id="btn-exp-prev" class="page-btn" onclick="mudarPaginaExp(-1)" disabled>◀</button>
                                    <span id="info-pagina-exp">Pág 1</span>
                                    <button id="btn-exp-next" class="page-btn" onclick="mudarPaginaExp(1)" disabled>▶</button>
                                </div>
                                <div style="font-size:0.8em; color:#aaa;">Exibir: 
                                    <select id="select-exp-tamanho" onchange="alterarTamanhoExp()" style="background:#222;color:#0f0;">
                                        <option value="10">10</option>
                                        <option value="50" selected>50</option>
                                        <option value="100">100</option>
                                    </select>
                                </div>
                            </div>
                        </div>
                        <div class="explorer-col">
                            <h3>🛒 Selecionados (<span id="cart-count">0</span>)</h3>
                            <button class="btn" style="width:100%; margin:0 0 15px 0;" onclick="baixarZip()">📦 Baixar em .ZIP</button>
                            <ul id="cart-list"></ul>
                        </div>
                        <div class="explorer-col">
                            <h3>👁️ Preview</h3>
                            <div id="preview-text" style="color:#aaa; font-size:0.9em;">Clique em um arquivo JPG.</div>
                            <img id="preview-img">
                            <div id="preview-details" style="margin-top:10px; font-size:0.8em; color:#ccc;"></div>
                        </div>
                    </div>

                    <script>
                        function switchTab(tab) {
                            document.getElementById('view-camera').style.display = (tab === 'camera') ? 'flex' : 'none';
                            document.getElementById('view-explorer').style.display = (tab === 'explorer') ? 'grid' : 'none';
                            document.getElementById('tabBtnCamera').className = 'tab-btn ' + ((tab === 'camera') ? 'active' : '');
                            document.getElementById('tabBtnExplorer').className = 'tab-btn ' + ((tab === 'explorer') ? 'active' : '');
                            if (tab === 'explorer' && document.getElementById('drive-select').options.length === 0) {
                                carregarDrives();
                            }
                        }

                        // ==========================================
                        // FIX BUG 1: A GRAVAÇÃO DO CANVAS
                        // ==========================================
                        const img = document.getElementById('video-feed');
                        const canvas = document.getElementById('canvas-feed');
                        const ctx = canvas.getContext('2d');
                        let mediaRecorder;
                        let chunks = [];
                        let autoSplitInterval;
                        let startRecordingTime; 
                        let gravacaoAtiva = false;

                        // Retirado o event listener de onload. Forçando a pintura ativamente.
                        function renderizarQuadroContinuo() {
                            if(img.complete && img.naturalWidth !== 0) {
                                ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
                            }
                        }
                        // Um timer fixo não pausa se a aba do navegador for minimizada
                        setInterval(renderizarQuadroContinuo, 50);

                        function iniciarGravacao() {
                            gravacaoAtiva = true;
                            iniciarCicloRecorder();
                            
                            autoSplitInterval = setInterval(() => {
                                if(mediaRecorder && mediaRecorder.state !== "inactive") {
                                    mediaRecorder.stop(); 
                                }
                            }, 5 * 60 * 1000);
                            
                            document.getElementById('btn-gravar').style.display = 'none';
                            document.getElementById('btn-parar').style.display = 'inline-block';
                        }

                        function iniciarCicloRecorder() {
                            const stream = canvas.captureStream(15);
                            mediaRecorder = new MediaRecorder(stream, { mimeType: 'video/webm' });
                            startRecordingTime = Date.now(); 
                            
                            mediaRecorder.ondataavailable = e => chunks.push(e.data);
                            
                            mediaRecorder.onstop = () => {
                                const duracao = Math.max(1, Math.round((Date.now() - startRecordingTime) / 1000));
                                salvarNoBackend(duracao);
                                if (gravacaoAtiva) iniciarCicloRecorder();
                            };
                            
                            mediaRecorder.start();
                        }

                        function pararGravacao() {
                            gravacaoAtiva = false;
                            clearInterval(autoSplitInterval);
                            if(mediaRecorder && mediaRecorder.state !== "inactive") {
                                mediaRecorder.stop();
                            }
                            document.getElementById('btn-gravar').style.display = 'inline-block';
                            document.getElementById('btn-parar').style.display = 'none';
                        }

                        async function salvarNoBackend(duracaoSegundos) {
                            document.getElementById('btn-gravar').innerText = "⏳ Salvando...";
                            const blob = new Blob(chunks, { type: 'video/webm' });
                            chunks = []; 
                            const formData = new FormData();
                            formData.append('video', blob, 'gravacao.webm');
                            formData.append('duration', duracaoSegundos); 
                            
                            try {
                                await fetch('/api/recordings', { method: 'POST', body: formData });
                            } catch(e) { console.error(e); }
                            
                            document.getElementById('btn-gravar').innerText = "⏺ Iniciar Gravação";
                            carregarListaGravacoes(); 
                        }

                        async function carregarCanais() {
                            try {
                                const res = await fetch('/api/cameras');
                                const data = await res.json();
                                const select = document.getElementById('select-camera');
                                select.innerHTML = "";
                                
                                data.disponiveis.forEach(camName => {
                                    const opt = document.createElement('option');
                                    opt.value = camName;
                                    opt.innerText = camName;
                                    if(camName === data.atual) opt.selected = true;
                                    select.appendChild(opt);
                                });
                            } catch(e) {
                                console.error("Erro ao carregar canais", e);
                            }
                        }

                        async function trocarCanal(nomeDesejado) {
                            if(!nomeDesejado) return;
                            const estavaGravando = gravacaoAtiva;
                            if(estavaGravando) pararGravacao();
                            
                            const formData = new FormData();
                            formData.append('cameraName', nomeDesejado);
                            
                            try {
                                document.getElementById('select-camera').disabled = true;
                                await fetch('/api/cameras/switch', { method: 'POST', body: formData });
                                document.getElementById('video-feed').src = "/video_feed?t=" + new Date().getTime();
                            } catch(e) {} finally {
                                document.getElementById('select-camera').disabled = false;
                                if(estavaGravando) iniciarGravacao();
                            }
                        }

                        // ==========================================
                        // LÓGICA DO DVR E CALENDÁRIO
                        // ==========================================
                        let todasGravacoes = [];
                        let gravacoesFiltradas = [];
                        let paginaAtual = 1;
                        let itensPorPagina = 10; 
                        const player = document.getElementById('player');

                        player.onerror = function() {
                            if(player.src && player.src !== window.location.href) {
                                alert('⚠️ Vídeo não encontrado.');
                                carregarListaGravacoes(); 
                            }
                        };

                        async function carregarListaGravacoes() {
                            try {
                                const res = await fetch('/api/recordings');
                                const texto = await res.text();
                                
                                if(texto && texto.trim() !== "") {
                                    const arquivos = texto.split(',');
                                    todasGravacoes = arquivos.map(arquivo => {
                                        const partes = arquivo.replace('.webm', '').split('_');
                                        const ms = parseInt(partes[1]);
                                        return { 
                                            nome: arquivo, 
                                            dataObj: new Date(ms),
                                            duracao: partes.length > 2 ? partes[2] : '?'
                                        };
                                    });
                                    todasGravacoes.sort((a, b) => b.dataObj - a.dataObj);
                                } else {
                                    todasGravacoes = [];
                                }
                                aplicarFiltroCalendario(); 
                            } catch (e) { console.error(e); }
                        }

                        function aplicarFiltroCalendario() {
                            const dataInput = document.getElementById('filtro-data').value;
                            if (dataInput) {
                                const [ano, mes, dia] = dataInput.split('-');
                                const filtroStr = `${dia}/${mes}/${ano}`;
                                
                                gravacoesFiltradas = todasGravacoes.filter(item => {
                                    return item.dataObj.toLocaleDateString('pt-BR') === filtroStr;
                                });
                            } else {
                                gravacoesFiltradas = [...todasGravacoes];
                            }
                            paginaAtual = 1;
                            renderizarPagina();
                        }

                        function limparFiltroCalendario() {
                            document.getElementById('filtro-data').value = "";
                            aplicarFiltroCalendario();
                        }

                        function renderizarPagina() {
                            const lista = document.getElementById('lista-gravacoes');
                            lista.innerHTML = "";
                            
                            if(gravacoesFiltradas.length === 0) {
                                lista.innerHTML = "<li>Nenhuma gravação para este período.</li>";
                                atualizarBotoesPaginacao();
                                return;
                            }

                            const inicio = (paginaAtual - 1) * itensPorPagina;
                            const fim = inicio + itensPorPagina;
                            const itensDaPagina = gravacoesFiltradas.slice(inicio, fim);
                            let dataGrupoAtual = '';

                            itensDaPagina.forEach(item => {
                                const dataFormatada = item.dataObj.toLocaleDateString('pt-BR');
                                if (dataFormatada !== dataGrupoAtual) {
                                    const cabecalho = document.createElement('div');
                                    cabecalho.className = 'date-group';
                                    cabecalho.innerText = '📅 ' + dataFormatada;
                                    cabecalho.style.cssText = 'font-weight:bold; margin-top:15px; border-bottom:1px dashed #333; padding-bottom:5px; color:#fff;';
                                    lista.appendChild(cabecalho);
                                    dataGrupoAtual = dataFormatada;
                                }

                                const li = document.createElement('li');
                                li.style.cssText = 'display:flex; justify-content:space-between; margin:8px 0; font-size:0.9em;';
                                
                                const span = document.createElement('span');
                                span.innerText = '▶ ' + item.dataObj.toLocaleTimeString('pt-BR') + ' (' + item.duracao + 's)';
                                span.style.cursor = 'pointer';
                                span.onclick = () => { player.src = '/api/recordings/' + item.nome; player.play(); };
                                
                                const btnDel = document.createElement('button');
                                btnDel.innerText = '🗑️';
                                btnDel.style.cssText = 'background:transparent; border:none; cursor:pointer;';
                                btnDel.onclick = async () => {
                                    if(confirm('Excluir do servidor?')) {
                                        await fetch('/api/recordings/' + item.nome, { method: 'DELETE' });
                                        carregarListaGravacoes(); 
                                    }
                                };
                                
                                li.appendChild(span);
                                li.appendChild(btnDel);
                                lista.appendChild(li);
                            });
                            atualizarBotoesPaginacao();
                        }

                        function mudarPagina(delta) { paginaAtual += delta; renderizarPagina(); }
                        function alterarTamanhoPagina() { itensPorPagina = parseInt(document.getElementById('select-tamanho').value); paginaAtual = 1; renderizarPagina(); }
                        
                        function atualizarBotoesPaginacao() {
                            const total = Math.ceil(gravacoesFiltradas.length / itensPorPagina);
                            document.getElementById('btn-prev').disabled = paginaAtual === 1;
                            document.getElementById('btn-next').disabled = paginaAtual >= total || total === 0;
                            document.getElementById('info-pagina').innerText = `Pág ${paginaAtual} de ${total || 1}`;
                        }

                        // ==========================================
                        // RESTO DO CÓDIGO DO FILE EXPLORER
                        // ==========================================
                        let caminhoAtual = "C:\\\\";
                        let arquivosAtuais = [];
                        let cart = [];
                        let paginaAtualExp = 1;
                        let itensPorPaginaExp = 50;

                        async function carregarDrives() {
                            try {
                                const res = await fetch('/api/explorer/drives');
                                const drives = await res.json();
                                const select = document.getElementById('drive-select');
                                drives.forEach(d => {
                                    const opt = document.createElement('option');
                                    opt.value = d; opt.innerText = d; select.appendChild(opt);
                                });
                                carregarDiretorio(drives[0]);
                            } catch (e) { console.error(e); }
                        }

                        async function carregarDiretorio(path) {
                            caminhoAtual = path;
                            document.getElementById('current-path-label').innerText = path;
                            try {
                                const res = await fetch('/api/explorer/list?dir=' + encodeURIComponent(path));
                                arquivosAtuais = await res.json();
                                paginaAtualExp = 1; renderizarExplorer();
                            } catch (e) { alert("Acesso Negado."); }
                        }

                        function subirDiretorio() {
                            let parent = caminhoAtual.replace(/\\\\[^\\\\]+\\\\?$/, '\\\\');
                            if (parent !== caminhoAtual) carregarDiretorio(parent);
                        }

                        function renderizarExplorer() {
                            const lista = document.getElementById('explorer-list');
                            lista.innerHTML = "";
                            const inicio = (paginaAtualExp - 1) * itensPorPaginaExp;
                            const itensDaPagina = arquivosAtuais.slice(inicio, inicio + itensPorPaginaExp);

                            itensDaPagina.forEach(file => {
                                const li = document.createElement('li');
                                li.className = 'file-item';
                                
                                const info = document.createElement('div');
                                info.className = 'file-info';
                                info.innerHTML = `<span class="file-name ${file.isDir ? 'is-dir' : ''}">${file.isDir ? '📁' : '🖼️'} ${file.name}</span>
                                                  <span class="file-meta">${file.date} | ${file.size}</span>`;
                                
                                li.onclick = () => file.isDir ? carregarDiretorio(file.path) : mostrarPreview(file);
                                li.appendChild(info);
                                
                                if (!file.isDir) {
                                    const btn = document.createElement('button');
                                    btn.className = 'file-btn-add'; btn.innerText = '+ ADD';
                                    btn.onclick = (e) => { e.stopPropagation(); adicionarAoCarrinho(file); };
                                    li.appendChild(btn);
                                }
                                lista.appendChild(li);
                            });
                            
                            const total = Math.ceil(arquivosAtuais.length / itensPorPaginaExp);
                            document.getElementById('btn-exp-prev').disabled = paginaAtualExp === 1;
                            document.getElementById('btn-exp-next').disabled = paginaAtualExp >= total || total === 0;
                            document.getElementById('info-pagina-exp').innerText = `Pág ${paginaAtualExp} de ${total || 1}`;
                        }

                        function mostrarPreview(file) {
                            document.getElementById('preview-text').style.display = 'none';
                            const img = document.getElementById('preview-img');
                            img.style.display = 'block';
                            img.src = '/api/explorer/preview?path=' + encodeURIComponent(file.path);
                            document.getElementById('preview-details').innerText = `${file.name}\\n${file.size}\\n${file.date}`;
                        }

                        function adicionarAoCarrinho(file) {
                            if (!cart.some(f => f.path === file.path)) { cart.push(file); renderizarCarrinho(); }
                        }
                        function removerDoCarrinho(path) { cart = cart.filter(f => f.path !== path); renderizarCarrinho(); }
                        function renderizarCarrinho() {
                            document.getElementById('cart-count').innerText = cart.length;
                            const lista = document.getElementById('cart-list');
                            lista.innerHTML = "";
                            cart.forEach(f => {
                                const li = document.createElement('li');
                                li.innerHTML = `<span>${f.name}</span><button class="btn-remove-cart" onclick="removerDoCarrinho('${f.path.replace(/\\/g, '\\\\')}')">X</button>`;
                                lista.appendChild(li);
                            });
                        }
                        function baixarZip() {
                            if (cart.length === 0) return alert("Selecione arquivos primeiro!");
                            window.location.href = '/api/explorer/download_zip?files=' + encodeURIComponent(cart.map(f => f.path).join('|'));
                        }
                        function mudarPaginaExp(d) { paginaAtualExp += d; renderizarExplorer(); }
                        function alterarTamanhoExp() { itensPorPaginaExp = parseInt(document.getElementById('select-exp-tamanho').value); paginaAtualExp = 1; renderizarExplorer(); }

                        // ==========================================
                        // INICIALIZAÇÃO E TELEMETRIA
                        // ==========================================
                        async function atualizarSaudeServidor() {
                            try {
                                const res = await fetch('/api/health');
                                if(!res.ok) return;
                                const dados = await res.json();
                                document.getElementById('val-cpu-sys').innerText = dados.cpu_sys.toFixed(1) + '%';
                                document.getElementById('val-cpu-proc').innerText = dados.cpu_proc.toFixed(1) + '%';
                                document.getElementById('val-ram-jvm').innerText = dados.ram_jvm + ' MB';
                                document.getElementById('val-ram-sys').innerText = dados.ram_sys_livre + ' / ' + dados.ram_sys_total + ' GB';
                            } catch (e) {
                                console.error("Falha na telemetria:", e);
                            }
                        }

                        // Inicializa todos os módulos com um leve atraso para garantir que o DOM renderizou
                        setTimeout(() => {
                            atualizarSaudeServidor();
                            setInterval(atualizarSaudeServidor, 3000);
                            carregarCanais();
                            carregarListaGravacoes();
                        }, 500);

                    </script>
                </body>
            </html>
        """;
    }
}