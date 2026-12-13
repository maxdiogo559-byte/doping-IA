package com.doping.ai

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import android.net.Uri
import android.util.Base64
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val API_BASE = "https://doping-ai-maxdiogo559.onrender.com"
private val http = OkHttpClient.Builder().connectTimeout(25, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()
data class ChatMessage(val role: String, val content: String)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status -> if (status == TextToSpeech.SUCCESS) tts?.language = Locale("pt", "BR") }
        setContent { DopingApp(
            onSpeak = { text, rate, pitch -> tts?.setSpeechRate(rate); tts?.setPitch(pitch); tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "doping-answer") },
            onVoice = { launchVoice() },
            onFile = { uri -> readAttachment(uri) },
            onImageUri = { uri -> encodeImage(uri) },
            onImageBitmap = { bitmap -> encodeBitmap(bitmap) },
            onShare = { text -> shareText(text) },
            onSavePdf = { uri, text -> writePdf(uri, text) }
        ) }
    }
    private fun readAttachment(uri: Uri): String {
        return try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return "Não foi possível ler o arquivo."
            val name = uri.lastPathSegment ?: "arquivo"
            if (name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".csv", true) || name.endsWith(".json", true)) String(bytes, Charsets.UTF_8).take(50000)
            else "Arquivo selecionado: $name (${bytes.size} bytes). Nesta versão, a leitura de conteúdo está habilitada para TXT, MD, CSV e JSON."
        } catch (e: Exception) { "Falha ao ler arquivo: ${e.message}" }
    }
    private fun encodeImage(uri: Uri): String {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("Não foi possível abrir a imagem.")
        if (bytes.size > 5 * 1024 * 1024) throw IllegalStateException("Imagem muito grande. Limite de 5 MB.")
        val mime = contentResolver.getType(uri) ?: "image/jpeg"
        return "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
    private fun encodeBitmap(bitmap: Bitmap): String {
        val scaled = if (bitmap.width > 1600 || bitmap.height > 1600) Bitmap.createScaledBitmap(bitmap, (bitmap.width * 1600f / maxOf(bitmap.width, bitmap.height)).toInt(), (bitmap.height * 1600f / maxOf(bitmap.width, bitmap.height)).toInt(), true) else bitmap
        val output = ByteArrayOutputStream(); scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)
        return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }
    private fun writePdf(uri: Uri, text: String) {
        val pdf = PdfDocument()
        val paint = Paint().apply { textSize = 11f; isAntiAlias = true }
        val pageWidth = 595; val pageHeight = 842; val margin = 42f; val lineHeight = 16f
        val allLines = mutableListOf<String>()
        text.lines().forEach { raw ->
            if (raw.isEmpty()) allLines.add("") else {
                var rest = raw
                while (rest.isNotEmpty()) { val count = paint.breakText(rest, true, pageWidth - margin * 2, null).coerceAtLeast(1); allLines.add(rest.substring(0, count)); rest = rest.substring(count) }
            }
        }
        val perPage = ((pageHeight - margin * 2) / lineHeight).toInt().coerceAtLeast(1)
        allLines.chunked(perPage).forEachIndexed { index, lines ->
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create())
            var y = margin
            lines.forEach { line -> page.canvas.drawText(line, margin, y, paint); y += lineHeight }
            pdf.finishPage(page)
        }
        try { contentResolver.openOutputStream(uri)?.use { pdf.writeTo(it) } ?: throw IllegalStateException("Não foi possível salvar o PDF.") }
        finally { pdf.close() }
    }
    private fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text); putExtra(Intent.EXTRA_TITLE, "Doping AI") }
        startActivity(Intent.createChooser(intent, "Compartilhar conteúdo"))
    }
    private fun launchVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale com a Doping AI")
        }
        try { startActivityForResult(intent, 710) } catch (_: Exception) { }
    }
    @Deprecated("Deprecated by Android, retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 710 && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) voiceResult.value = spoken
        }
    }
    companion object { val voiceResult = mutableStateOf("") }
    override fun onDestroy() { tts?.stop(); tts?.shutdown(); super.onDestroy() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DopingApp(onSpeak: (String, Float, Float) -> Unit, onVoice: () -> Unit, onFile: (Uri) -> String, onImageUri: (Uri) -> String, onImageBitmap: (Bitmap) -> String, onShare: (String) -> Unit, onSavePdf: (Uri, String) -> Unit) {
    val navy = Color(0xFF10131A); val panel = Color(0xFF1B202B); val blue = Color(0xFF9BB8FF)
    val appContext = LocalContext.current
    var messages by remember { mutableStateOf(loadMessages(appContext)) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var serverStatus by remember { mutableStateOf("Servidor ainda não verificado.") }
    var showSettings by remember { mutableStateOf(false) }
    var autoSpeak by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf("pollinations") }
    var personality by remember { mutableStateOf("Você é Doping AI. Responda em português brasileiro, com clareza e exemplos.") }
    var learningNotes by remember { mutableStateOf(appContext.getSharedPreferences("doping_ai_memory", Context.MODE_PRIVATE).getString("lessons", "") ?: "") }
    var voiceRate by remember { mutableFloatStateOf(1f) }
    var voicePitch by remember { mutableFloatStateOf(1f) }
    var attachedText by remember { mutableStateOf("") }
    var attachedImage by remember { mutableStateOf("") }
    var toolMode by remember { mutableStateOf("chat") }
    val buildModes = listOf("html" to "HTML/Site", "app" to "App", "slides" to "Slides", "video" to "Vídeo")
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { attachedText = onFile(uri); notice = "Arquivo carregado. Faça uma pergunta sobre ele." } }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null) try { onSavePdf(uri, messages.joinToString("\n\n") { (if (it.role == "user") "Você: " else "Doping AI: ") + it.content }); notice = "PDF salvo com sucesso." } catch (e: Exception) { notice = e.message ?: "Falha ao gerar PDF." } }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) try { attachedImage = onImageUri(uri); notice = "Imagem anexada. Peça para analisar."; toolMode = "vision" } catch (e: Exception) { notice = e.message ?: "Falha ao abrir imagem." } }
    val cameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap -> if (bitmap != null) try { attachedImage = onImageBitmap(bitmap); notice = "Foto capturada. Peça para analisar."; toolMode = "vision" } catch (e: Exception) { notice = e.message ?: "Falha ao processar foto." } }
    val scope = rememberCoroutineScope()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) onVoice() else notice = "Permissão do microfone negada. Ative-a nas configurações do Android." }
    val listState = rememberLazyListState()
    val voiceText by MainActivity.voiceResult
    LaunchedEffect(messages) { appContext.getSharedPreferences("doping_ai_history", Context.MODE_PRIVATE).edit().putString("messages", JSONArray().also { arr -> messages.takeLast(100).forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) } }.toString()).apply() }
    LaunchedEffect(voiceText) { if (voiceText.isNotBlank()) { input = (input + " " + voiceText).trim(); MainActivity.voiceResult.value = "" } }
    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    MaterialTheme(colorScheme = darkColorScheme(primary = blue, background = navy, surface = panel)) {
        Scaffold(containerColor = navy, topBar = {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically) { Image(painter = painterResource(id = R.drawable.ic_launcher), contentDescription = "Ícone Doping AI", modifier = Modifier.size(38.dp)); Spacer(Modifier.width(10.dp)); Column { Text("Doping AI", fontWeight = FontWeight.Bold); Text("Assistente inteligente", fontSize = 11.sp, color = Color.LightGray) } } },
                actions = { IconButton(onClick = { if (messages.isNotEmpty()) onShare(messages.joinToString("\n\n") { (if (it.role == "user") "Você: " else "Doping AI: ") + it.content }) else notice = "Não há conversa para compartilhar." }) { Icon(Icons.Default.Share, "Compartilhar conversa", tint = Color.White) }; IconButton(onClick = { if (messages.isNotEmpty()) pdfPicker.launch("DopingAI-conversa.pdf") else notice = "Não há conversa para exportar." }) { Icon(Icons.Default.PictureAsPdf, "Exportar PDF", tint = Color.White) }; IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Tune, "Configurações", tint = Color.White) }; IconButton(onClick = { messages = emptyList(); notice = "Nova conversa iniciada." }) { Icon(Icons.Default.Add, "Nova conversa", tint = Color.White) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = navy)
            )
        }, bottomBar = {
            Column(Modifier.background(navy).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (notice.isNotBlank()) { Text(notice, color = blue, fontSize = 12.sp); Spacer(Modifier.height(5.dp)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    buildModes.forEach { (mode, label) -> FilterChip(selected = toolMode == mode, onClick = { toolMode = if (toolMode == mode) "chat" else mode; notice = if (toolMode == "chat") "Modo de conversa." else "Modo de criação: $label. Descreva o que deseja." }, label = { Text(label, fontSize = 11.sp) }) }
                }
                Surface(color = panel, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text(if (toolMode == "image") "Descreva a imagem que deseja gerar…" else if (toolMode == "research") "O que deseja pesquisar na web?" else if (toolMode == "vision") "O que deseja saber sobre a imagem?" else if (toolMode == "html") "Descreva o site ou HTML que deseja criar…" else if (toolMode == "app") "Descreva o aplicativo que deseja desenvolver…" else if (toolMode == "slides") "Descreva a apresentação que deseja criar…" else if (toolMode == "video") "Descreva o vídeo e o roteiro desejado…" else "Pergunte qualquer coisa…", color = Color.Gray) }, minLines = 1, maxLines = 5, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent, focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Row { IconButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }) { Icon(Icons.Default.Mic, "Falar", tint = blue) }; IconButton(onClick = { filePicker.launch(arrayOf("text/*", "application/json", "application/pdf")) }) { Icon(Icons.Default.AttachFile, "Anexar arquivo", tint = Color.LightGray) }; IconButton(onClick = { imagePicker.launch("image/*") }) { Icon(Icons.Default.PhotoLibrary, "Galeria", tint = Color.LightGray) }; IconButton(onClick = { cameraPicker.launch(null) }) { Icon(Icons.Default.PhotoCamera, "Câmera", tint = Color.LightGray) }; IconButton(onClick = { toolMode = "research"; notice = "Modo de pesquisa web selecionado." }) { Icon(Icons.Default.Search, "Pesquisar na web", tint = Color.LightGray) }; IconButton(onClick = { toolMode = "image"; notice = "Modo de geração de imagem selecionado." }) { Icon(Icons.Default.Image, "Gerar imagem", tint = Color.LightGray) } }
                            FilledIconButton(onClick = {
                                val question = input.trim() + if (attachedText.isNotBlank()) "\n\nConteúdo do arquivo anexado:\n" + attachedText else ""
                                if (question.isNotEmpty() && !busy) {
                                    val updated = messages + ChatMessage("user", question); messages = updated; input = ""; busy = true; notice = ""
                                    scope.launch {
                                        try {
                                            val answer = withContext(Dispatchers.IO) { when (toolMode) { "research" -> requestResearch(question); "image" -> requestImage(question); "vision" -> requestVision(attachedImage, question.ifBlank { "Descreva detalhadamente esta imagem em português brasileiro." }); else -> requestChat(updated, provider, personality + modeInstructions(toolMode) + if (learningNotes.isBlank()) "" else "\n\nAprendizados salvos pelo usuário para melhorar respostas futuras:\n" + learningNotes) } }
                                            messages = updated + ChatMessage("assistant", answer)
                                            attachedText = ""
                                            attachedImage = ""
                                            toolMode = "chat"
                                            if (autoSpeak) onSpeak(answer, voiceRate, voicePitch)
                                        } catch (e: Exception) { notice = e.message ?: "Falha ao conversar com o servidor." }
                                        finally { busy = false }
                                    }
                                }
                            }, enabled = !busy && input.isNotBlank()) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Send, "Enviar") }
                        }
                    }
                }
                Text("A IA pode cometer erros. Confira informações importantes.", color = Color.Gray, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
            }
        }
        ) { padding ->
            if (showSettings) {
                Column(Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
                    Text("Configurações", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = personality, onValueChange = { personality = it }, label = { Text("Personalidade e instruções") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    Spacer(Modifier.height(12.dp))
                    Text("Memória de aprendizado", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Anote correções e preferências. A Doping AI enviará essas lições junto às próximas perguntas para evitar repetir erros.", color = Color.LightGray, fontSize = 12.sp)
                    OutlinedTextField(value = learningNotes, onValueChange = { learningNotes = it; appContext.getSharedPreferences("doping_ai_memory", Context.MODE_PRIVATE).edit().putString("lessons", it).apply() }, label = { Text("O que ela deve aprender?") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7)
                    Spacer(Modifier.height(18.dp))
                    Text("Servidor e conectores", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Button(onClick = { scope.launch { serverStatus = "Verificando servidor…"; serverStatus = try { withContext(Dispatchers.IO) { requestHealth() } } catch (e: Exception) { "Servidor indisponível: ${e.message}" } } }) { Text("Testar servidor") }
                    Text(serverStatus, color = Color.LightGray, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("Provedor de IA", color = Color.White)
                    listOf("pollinations" to "IA gratuita automática", "gemini" to "Gemini (chave no servidor)", "openai" to "OpenAI (chave no servidor)").forEach { (id, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = provider == id, onClick = { provider = id }); Text(label, color = Color.White) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it }); Spacer(Modifier.width(8.dp)); Text("Ler respostas em voz alta", color = Color.White) }
                    Text("Velocidade da voz: ${"%.1f".format(voiceRate)}x", color = Color.White)
                    Slider(value = voiceRate, onValueChange = { voiceRate = it }, valueRange = 0.7f..1.5f)
                    Text("Tom da voz: ${"%.1f".format(voicePitch)}", color = Color.White)
                    Slider(value = voicePitch, onValueChange = { voicePitch = it }, valueRange = 0.7f..1.4f)
                    Spacer(Modifier.height(12.dp)); Button(onClick = { showSettings = false }) { Text("Concluído") }
                }
            } else if (messages.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(color = panel, shape = CircleShape, modifier = Modifier.size(76.dp)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.AutoAwesome, null, tint = blue, modifier = Modifier.size(38.dp)) } }
                    Spacer(Modifier.height(22.dp)); Text("Em que posso ajudar?", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                    Text("Converse, crie ideias e desenvolva projetos.", color = Color.LightGray, modifier = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(22.dp))
                    listOf("Explique um assunto de forma simples", "Ajude com uma ideia de aplicativo", "Crie um plano de estudos").forEach { suggestion ->
                        OutlinedButton(onClick = { input = suggestion }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(suggestion, color = Color.White) }
                    }
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(messages) { msg ->
                        Row(horizontalArrangement = if (msg.role == "user") Arrangement.End else Arrangement.Start, modifier = Modifier.fillMaxWidth()) {
                            Surface(color = if (msg.role == "user") Color(0xFF26364F) else panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth(if (msg.role == "user") .88f else .96f)) {
                                Column(Modifier.padding(15.dp)) {
                                    Text(if (msg.role == "user") "Você" else "Doping AI", color = blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(5.dp)); Text(msg.content, color = Color.White, lineHeight = 22.sp)
                                    if (msg.role == "assistant") TextButton(onClick = { onSpeak(msg.content, voiceRate, voicePitch) }) { Icon(Icons.Default.VolumeUp, null); Text("Ouvir") }
                                }
                            }
                        }
                    }
                    if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Doping AI está pensando…", color = Color.LightGray) } }
                }
            }
        }
    }
}

private fun requestChat(history: List<ChatMessage>, provider: String, personality: String): String {
    val arr = JSONArray()
    history.takeLast(20).forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) }
    val payload = JSONObject().put("provider", provider).put("system", personality).put("messages", arr)
    val request = Request.Builder().url("$API_BASE/api/chat").post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
    http.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException(JSONObject(body).optString("error", "Erro do servidor HTTP ${response.code}."))
        return JSONObject(body).optString("answer", "O servidor retornou uma resposta vazia.")
    }
}


private fun requestResearch(query: String): String {
    val payload = JSONObject().put("query", query)
    return postApi("/api/research", payload) { obj ->
        val out = StringBuilder(obj.optString("answer"))
        val results = obj.optJSONArray("results") ?: JSONArray()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            out.append("\n\n").append(item.optString("title")).append("\n").append(item.optString("url")).append("\n").append(item.optString("content"))
        }
        out.toString()
    }
}
private fun requestVision(image: String, prompt: String): String {
    if (image.isBlank()) throw IllegalStateException("Escolha uma imagem ou tire uma foto primeiro.")
    return postApi("/api/vision", JSONObject().put("image", image).put("prompt", prompt)) { it.optString("answer", "O servidor não retornou uma análise.") }
}
private fun requestImage(prompt: String): String {
    val obj = postApi("/api/image", JSONObject().put("prompt", prompt)) { it }
    val url = obj.optString("image")
    if (url.isBlank()) throw IllegalStateException("O servidor não retornou o link da imagem.")
    return "Imagem gerada! Abra ou copie este link:\n$url"
}
private fun <T> postApi(path: String, payload: JSONObject, parse: (JSONObject) -> T): T {
    val request = Request.Builder().url("$API_BASE$path").post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
    http.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        val obj = JSONObject(body)
        if (!response.isSuccessful) throw IllegalStateException(obj.optString("error", "Erro HTTP ${response.code}."))
        return parse(obj)
    }
}

private fun loadMessages(context: Context): List<ChatMessage> = try {
    val raw = context.getSharedPreferences("doping_ai_history", Context.MODE_PRIVATE).getString("messages", "[]") ?: "[]"
    val arr = JSONArray(raw)
    (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { ChatMessage(it.optString("role", "user"), it.optString("content")) } }
} catch (_: Exception) { emptyList() }

private fun modeInstructions(mode: String): String = when (mode) {
    "html" -> "\n\nMODO CRIAR SITE/HTML: entregue um arquivo HTML completo, funcional, responsivo e autocontido, com CSS e JavaScript embutidos quando possível. Explique como salvar como index.html. Não afirme que publicou o site."
    "app" -> "\n\nMODO DESENVOLVER APLICATIVO: proponha arquitetura, estrutura de arquivos e código executável por etapas. Inclua instruções de build e testes. Não afirme que compilou um APK se não compilou."
    "slides" -> "\n\nMODO APRESENTAÇÃO: crie uma apresentação estruturada slide a slide, com título, texto curto, notas do apresentador e sugestões visuais."
    "video" -> "\n\nMODO VÍDEO: crie roteiro, cenas, narração, textos na tela e prompts visuais com duração estimada. Não afirme que renderizou um vídeo."
    else -> ""
}

private fun requestHealth(): String {
    val request = Request.Builder().url("$API_BASE/api/health").get().build()
    http.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
        val obj = JSONObject(body)
        val providers = obj.optJSONObject("providers") ?: JSONObject()
        val connectors = obj.optJSONObject("connectors") ?: JSONObject()
        return buildString {
            append(if (obj.optBoolean("ok")) "Servidor online" else "Servidor sem confirmação")
            append("\nIA gratuita: ").append(if (providers.optBoolean("freeAI")) "disponível" else "não confirmada")
            append("\nPesquisa web: ").append(if (providers.optBoolean("freeSearch")) "disponível" else "não confirmada")
            append("\nGeração de imagem: ").append(if (providers.optBoolean("freeImages")) "disponível" else "não confirmada")
            append("\nGoogle Drive: ").append(if (connectors.optBoolean("googleDrive")) "configurado no servidor" else "não conectado")
            append("\nNotion: ").append(if (connectors.optBoolean("notion")) "configurado no servidor" else "não conectado")
            append("\nGitHub: ").append(if (connectors.optBoolean("github")) "configurado no servidor" else "não conectado")
        }
    }
}
