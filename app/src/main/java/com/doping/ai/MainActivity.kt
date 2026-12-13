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
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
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
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val API_BASE = "https://doping-ai-maxdiogo559.onrender.com"
private val http = OkHttpClient.Builder().connectTimeout(25, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()
data class ChatMessage(val role: String, val content: String)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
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
            val mime = contentResolver.getType(uri).orEmpty()
            when {
                mime == "application/pdf" || name.endsWith(".pdf", true) -> {
                    if (bytes.size > 20 * 1024 * 1024) throw IllegalStateException("PDF muito grande. Limite: 20 MB.")
                    PDDocument.load(bytes).use { document ->
                        val extracted = PDFTextStripper().getText(document).trim()
                        if (extracted.isBlank()) "O PDF não contém texto selecionável. Se for um documento digitalizado, envie as páginas como imagens para análise."
                        else "Conteúdo extraído do PDF ($name):\\n" + extracted.take(60000)
                    }
                }
                mime.startsWith("text/") || name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".csv", true) || name.endsWith(".json", true) -> String(bytes, Charsets.UTF_8).take(50000)
                else -> "Arquivo selecionado: $name (${bytes.size} bytes). Formatos com leitura de texto: PDF, TXT, MD, CSV e JSON."
            }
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
private fun DopingApp(
    onSpeak: (String, Float, Float) -> Unit,
    onVoice: () -> Unit,
    onFile: (Uri) -> String,
    onImageUri: (Uri) -> String,
    onImageBitmap: (Bitmap) -> String,
    onShare: (String) -> Unit,
    onSavePdf: (Uri, String) -> Unit
) {
    val bg = Color(0xFF070B18)
    val surface = Color(0xFF111A30)
    val surface2 = Color(0xFF182544)
    val accent = Color(0xFF8B5CFF)
    val cyan = Color(0xFF20C7FF)
    val appContext = LocalContext.current
    var messages by remember { mutableStateOf(loadMessages(appContext)) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var serverStatus by remember { mutableStateOf("Servidor ainda não verificado.") }
    var showSettings by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf("Início") }
    val connectorUserId = remember { appContext.getSharedPreferences("doping_ai_connectors", Context.MODE_PRIVATE).getString("user_id", null) ?: UUID.randomUUID().toString().replace("-", "").also { appContext.getSharedPreferences("doping_ai_connectors", Context.MODE_PRIVATE).edit().putString("user_id", it).apply() } }
    val settingsPrefs = remember { appContext.getSharedPreferences("doping_ai_settings", Context.MODE_PRIVATE) }
    var autoSpeak by remember { mutableStateOf(settingsPrefs.getBoolean("auto_speak", false)) }
    var provider by remember { mutableStateOf(settingsPrefs.getString("provider", "pollinations") ?: "pollinations") }
    var personality by remember { mutableStateOf(settingsPrefs.getString("personality", "Você é Doping AI. Responda em português brasileiro, com clareza, precisão e exemplos. Seja honesto sobre limitações e nunca diga que executou algo que não executou.") ?: "Você é Doping AI. Responda em português brasileiro, com clareza, precisão e exemplos.") }
    var learningNotes by remember { mutableStateOf(appContext.getSharedPreferences("doping_ai_memory", Context.MODE_PRIVATE).getString("lessons", "") ?: "") }
    var voiceRate by remember { mutableFloatStateOf(settingsPrefs.getFloat("voice_rate", 1f)) }
    var voicePitch by remember { mutableFloatStateOf(settingsPrefs.getFloat("voice_pitch", 1f)) }
    var attachedText by remember { mutableStateOf("") }
    var attachedImage by remember { mutableStateOf("") }
    var toolMode by remember { mutableStateOf("chat") }
    val buildModes = listOf("html" to "Site", "app" to "Aplicativo", "slides" to "Apresentação", "video" to "Roteiro de vídeo")
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { attachedText = onFile(uri); notice = "Arquivo anexado. Faça uma pergunta sobre ele." }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) try {
            onSavePdf(uri, messages.joinToString("\n\n") { (if (it.role == "user") "Você: " else "Doping AI: ") + it.content })
            notice = "PDF salvo com sucesso."
        } catch (e: Exception) { notice = e.message ?: "Falha ao gerar PDF." }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) try { attachedImage = onImageUri(uri); notice = "Imagem anexada. Pergunte o que deseja analisar."; toolMode = "vision" }
        catch (e: Exception) { notice = e.message ?: "Falha ao abrir imagem." }
    }
    val cameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) try { attachedImage = onImageBitmap(bitmap); notice = "Foto pronta para análise."; toolMode = "vision" }
        catch (e: Exception) { notice = e.message ?: "Falha ao processar foto." }
    }
    val scope = rememberCoroutineScope()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onVoice() else notice = "Permissão do microfone negada. Ative-a nas configurações do Android."
    }
    val listState = rememberLazyListState()
    val voiceText by MainActivity.voiceResult
    LaunchedEffect(provider, personality, autoSpeak, voiceRate, voicePitch) {
        settingsPrefs.edit()
            .putString("provider", provider)
            .putString("personality", personality)
            .putBoolean("auto_speak", autoSpeak)
            .putFloat("voice_rate", voiceRate)
            .putFloat("voice_pitch", voicePitch)
            .apply()
    }
    LaunchedEffect(messages) {
        appContext.getSharedPreferences("doping_ai_history", Context.MODE_PRIVATE).edit()
            .putString("messages", JSONArray().also { arr ->
                messages.takeLast(100).forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) }
            }.toString()).apply()
    }
    LaunchedEffect(voiceText) {
        if (voiceText.isNotBlank()) { input = (input + " " + voiceText).trim(); MainActivity.voiceResult.value = "" }
    }
    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = accent, secondary = cyan, background = bg, surface = surface)) {
        Scaffold(
            containerColor = bg,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { if (showSettings) { showSettings = false; selectedTab = "Início" } else { selectedTab = "Explorar" }; notice = "" }) {
                            Icon(if (showSettings) Icons.Default.ArrowBack else Icons.Default.Menu, if (showSettings) "Voltar" else "Explorar", tint = Color.White)
                        }
                    },
                    title = {
                        Column {
                            Text(if (showSettings || selectedTab == "Configurações") "Configurações" else if (selectedTab == "Explorar") "Explorar ferramentas" else if (selectedTab == "Histórico") "Histórico de conversas" else "Doping AI", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                            if (!showSettings) Text("Assistente inteligente", color = Color.LightGray, fontSize = 11.sp)
                        }
                    },
                    actions = {
                        if (!showSettings) {
                            IconButton(onClick = { if (messages.isNotEmpty()) onShare(messages.joinToString("\n\n") { (if (it.role == "user") "Você: " else "Doping AI: ") + it.content }) else notice = "Não há conversa para compartilhar." }) {
                                Icon(Icons.Default.Share, "Compartilhar", tint = Color.White)
                            }
                            IconButton(onClick = { if (messages.isNotEmpty()) pdfPicker.launch("DopingAI-conversa.pdf") else notice = "Não há conversa para exportar." }) {
                                Icon(Icons.Default.PictureAsPdf, "Exportar PDF", tint = Color.White)
                            }
                            IconButton(onClick = { messages = emptyList(); attachedText = ""; attachedImage = ""; toolMode = "chat"; notice = "Nova conversa iniciada." }) {
                                Icon(Icons.Default.Add, "Nova conversa", tint = Color.White)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = bg)
                )
            },
            bottomBar = {
                if (!showSettings && selectedTab != "Configurações" && selectedTab != "Explorar" && selectedTab != "Histórico") {
                    Column(
                        Modifier.fillMaxWidth().background(bg).navigationBarsPadding().imePadding()
                            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
                    ) {
                        if (toolMode != "chat") {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                                Surface(color = surface2, shape = RoundedCornerShape(20.dp)) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.AutoAwesome, null, tint = accent, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            when (toolMode) {
                                                "research" -> "Pesquisa na web"
                                                "image" -> "Gerar imagem"
                                                "vision" -> "Analisar imagem"
                                                else -> buildModes.firstOrNull { it.first == toolMode }?.second ?: "Modo especial"
                                            },
                                            color = Color.White, fontSize = 12.sp
                                        )
                                        IconButton(onClick = { toolMode = "chat" }, modifier = Modifier.size(24.dp)) {
                                            Icon(Icons.Default.Close, "Fechar modo", tint = Color.LightGray, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }
                        if (attachedText.isNotBlank() || attachedImage.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                                Icon(Icons.Default.AttachFile, null, tint = accent, modifier = Modifier.size(16.dp))
                                Text(if (attachedImage.isNotBlank()) "Imagem anexada" else "Arquivo anexado", color = Color.LightGray, fontSize = 12.sp)
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { attachedText = ""; attachedImage = ""; if (toolMode == "vision") toolMode = "chat" }) { Text("Remover") }
                            }
                        }
                        Surface(color = surface, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                OutlinedTextField(
                                    value = input,
                                    onValueChange = { input = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = {
                                        Text(
                                            when (toolMode) {
                                                "research" -> "O que você quer pesquisar?"
                                                "image" -> "Descreva a imagem para criar..."
                                                "vision" -> "Pergunte sobre a imagem..."
                                                "html" -> "Descreva o site que deseja..."
                                                "app" -> "Descreva o aplicativo..."
                                                "slides" -> "Qual apresentação vamos criar?"
                                                "video" -> "Descreva o vídeo..."
                                                else -> "Pergunte à Doping AI"
                                            },
                                            color = Color(0xFFB7BBC2)
                                        )
                                    },
                                    minLines = 1,
                                    maxLines = 5,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        cursorColor = accent
                                    )
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    IconButton(onClick = { filePicker.launch(arrayOf("text/*", "application/json", "application/pdf")) }) {
                                        Icon(Icons.Default.Add, "Anexar arquivo", tint = Color.White)
                                    }
                                    IconButton(onClick = { imagePicker.launch("image/*") }) {
                                        Icon(Icons.Default.Image, "Escolher imagem", tint = Color.White)
                                    }
                                    IconButton(onClick = { cameraPicker.launch(null) }) {
                                        Icon(Icons.Default.PhotoCamera, "Tirar foto", tint = Color.White)
                                    }
                                    IconButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }) {
                                        Icon(Icons.Default.Mic, "Falar", tint = accent)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    FilledIconButton(
                                        onClick = {
                                            val question = input.trim() + if (attachedText.isNotBlank()) "\n\nConteúdo do arquivo anexado:\n" + attachedText else ""
                                            if ((question.isNotBlank() || attachedImage.isNotBlank()) && !busy) {
                                                val safeQuestion = if (question.isBlank()) "Analise a imagem anexada detalhadamente em português brasileiro." else question
                                                val updated = messages + ChatMessage("user", safeQuestion)
                                                messages = updated
                                                input = ""
                                                busy = true
                                                notice = ""
                                                scope.launch {
                                                    try {
                                                        val answer = withContext(Dispatchers.IO) {
                                                            when (toolMode) {
                                                                "research" -> requestResearch(safeQuestion)
                                                                "image" -> requestImage(safeQuestion)
                                                                "vision" -> requestVision(attachedImage, safeQuestion)
                                                                else -> requestChat(
                                                                    updated, provider,
                                                                    personality + modeInstructions(toolMode) +
                                                                        if (learningNotes.isBlank()) "" else "\n\nAprendizados salvos pelo usuário:\n" + learningNotes
                                                                )
                                                            }
                                                        }
                                                        messages = updated + ChatMessage("assistant", answer)
                                                        attachedText = ""
                                                        attachedImage = ""
                                                        toolMode = "chat"
                                                        if (autoSpeak) onSpeak(answer, voiceRate, voicePitch)
                                                    } catch (e: Exception) {
                                                        notice = e.message ?: "Falha ao conversar com o servidor."
                                                    } finally { busy = false }
                                                }
                                            }
                                        },
                                        enabled = !busy && (input.isNotBlank() || attachedImage.isNotBlank()),
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = accent, contentColor = Color(0xFF17202D))
                                    ) {
                                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Icon(Icons.Default.ArrowUpward, "Enviar")
                                    }
                                }
                            }
                        }
                        if (notice.isNotBlank()) {
                            Text(notice, color = accent, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp, top = 5.dp))
                        }
                        Text("A Doping AI pode cometer erros. Confira informações importantes.", color = Color(0xFF858A92), fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 5.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                            listOf("Início" to Icons.Default.Home, "Histórico" to Icons.Default.History, "Explorar" to Icons.Default.Explore, "Configurações" to Icons.Default.Settings).forEach { (tab, icon) ->
                                TextButton(onClick = { selectedTab = tab; showSettings = tab == "Configurações" }) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(icon, null, tint = if (selectedTab == tab) accent else Color.LightGray)
                                        Text(tab, color = if (selectedTab == tab) Color.White else Color.LightGray, fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { padding ->
            if (showSettings || selectedTab == "Configurações") {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Text("Personalização", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        OutlinedTextField(value = personality, onValueChange = { personality = it }, label = { Text("Instruções da IA") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
                    }
                    item {
                        Text("Memória", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Salve preferências e correções que serão enviadas junto às próximas perguntas. Isso não altera nem treina o modelo.", color = Color.LightGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = learningNotes,
                            onValueChange = {
                                learningNotes = it
                                appContext.getSharedPreferences("doping_ai_memory", Context.MODE_PRIVATE).edit().putString("lessons", it).apply()
                            },
                            label = { Text("O que a IA deve levar em conta?") },
                            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7
                        )
                    }
                    item {
                        Text("Modelo e servidor", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        listOf("pollinations" to "Automático — provedores públicos e configurados", "gemini" to "Gemini — requer chave no servidor", "openai" to "OpenAI — requer chave no servidor").forEach { (id, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = provider == id, onClick = { provider = id })
                                Text(label, color = Color.White, fontSize = 13.sp)
                            }
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    serverStatus = "Verificando servidor..."
                                    serverStatus = try { withContext(Dispatchers.IO) { requestHealth() } }
                                    catch (e: Exception) { "Servidor indisponível: " + (e.message ?: "erro desconhecido") }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = surface2, contentColor = Color.White)
                        ) { Icon(Icons.Default.Cloud, null); Spacer(Modifier.width(8.dp)); Text("Testar conexão") }
                        Text(serverStatus, color = Color.LightGray, fontSize = 12.sp)
                    }
                    item {
                        Text("Voz", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it })
                            Spacer(Modifier.width(8.dp))
                            Text("Ler respostas automaticamente", color = Color.White, fontSize = 13.sp)
                        }
                        Text("Velocidade: " + "%.1f".format(voiceRate) + "x", color = Color.White, fontSize = 12.sp)
                        Slider(value = voiceRate, onValueChange = { voiceRate = it }, valueRange = 0.7f..1.5f)
                        Text("Tom: " + "%.1f".format(voicePitch), color = Color.White, fontSize = 12.sp)
                        Slider(value = voicePitch, onValueChange = { voicePitch = it }, valueRange = 0.7f..1.4f)
                    }
                    item {
                        OutlinedButton(onClick = { showSettings = false }, modifier = Modifier.fillMaxWidth()) { Text("Voltar para a conversa") }
                    }
                }
            } else if (selectedTab == "Explorar") {
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp), contentPadding = PaddingValues(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { Text("O que você quer fazer?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold); Text("Escolha uma ferramenta para começar.", color = Color.LightGray, fontSize = 13.sp) }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("Pesquisa avançada" to "research", "Gerar imagem" to "image", "Analisar imagem" to "vision", "Criar site" to "html", "Desenvolver aplicativo" to "app", "Criar apresentação" to "slides", "Roteiro de vídeo" to "video").forEach { (label, mode) ->
                                Card(onClick = { toolMode = mode; selectedTab = "Início"; notice = "Modo $label selecionado. Escreva seu pedido na conversa." }, colors = CardDefaults.cardColors(containerColor = surface), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(when(mode) { "research" -> Icons.Default.Search; "image" -> Icons.Default.Image; "vision" -> Icons.Default.Visibility; "html" -> Icons.Default.Language; "app" -> Icons.Default.Code; "slides" -> Icons.Default.Slideshow; else -> Icons.Default.Movie }, null, tint = cyan)
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) { Text(label, color = Color.White, fontWeight = FontWeight.SemiBold); Text("Abrir ferramenta no chat", color = Color.LightGray, fontSize = 11.sp) }
                                        Icon(Icons.Default.ChevronRight, null, tint = accent)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Conectores reais", color = accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text("Autorize cada serviço com sua própria conta. As credenciais ficam no servidor.", color = Color.LightGray, fontSize = 11.sp)
                            listOf("Google Drive" to "google", "Notion" to "notion", "GitHub" to "github").forEach { (name, key) ->
                                Card(colors = CardDefaults.cardColors(containerColor = surface), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Extension, null, tint = cyan)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("OAuth pelo servidor", color = Color.LightGray, fontSize = 10.sp)
                                        }
                                        Button(onClick = {
                                            scope.launch {
                                                notice = "Abrindo autorização de $name..."
                                                try {
                                                    val authUrl = withContext(Dispatchers.IO) { startConnector(key, connectorUserId) }
                                                    appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                                    notice = "Autorize $name no navegador e depois volte ao app."
                                                } catch (e: Exception) { notice = e.message ?: "Não foi possível iniciar a conexão." }
                                            }
                                        }, colors = ButtonDefaults.buttonColors(containerColor = accent)) { Text("Conectar", fontSize = 11.sp) }
                                    }
                                }
                            }
                            Text("Após autorizar, use Testar conexão para conferir a configuração do servidor. Drive lista arquivos, Notion pesquisa páginas e GitHub lista repositórios.", color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                }
            } else if (selectedTab == "Histórico") {
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp), contentPadding = PaddingValues(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("Conversas neste dispositivo", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold); Text("O histórico salvo localmente aparece abaixo.", color = Color.LightGray, fontSize = 12.sp) }
                    if (messages.isEmpty()) item { Text("Nenhuma conversa salva ainda.", color = Color.LightGray) } else item { Card(colors = CardDefaults.cardColors(containerColor = surface), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(messages.firstOrNull { it.role == "user" }?.content?.take(90) ?: "Conversa", color = Color.White, fontWeight = FontWeight.SemiBold); Text("${messages.size} mensagens", color = Color.LightGray, fontSize = 11.sp); TextButton(onClick = { selectedTab = "Início" }) { Text("Abrir conversa") } } } }
                    item { OutlinedButton(onClick = { messages = emptyList(); selectedTab = "Início"; notice = "Histórico desta conversa limpo." }, modifier = Modifier.fillMaxWidth()) { Text("Limpar conversa atual") } }
                }
            } else if (messages.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("DOPING AI", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Text("Seu assistente inteligente", color = Color.White, fontSize = 14.sp)
                            }
                            Surface(color = Color(0xFF14243B), shape = CircleShape) {
                                Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(7.dp).background(Color(0xFF39D98A), CircleShape))
                                    Spacer(Modifier.width(7.dp))
                                    Text("Pronto para ajudar", color = Color(0xFFD5E7F5), fontSize = 10.sp)
                                }
                            }
                        }
                    }
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF14213D))
                        ) {
                            Box(Modifier.fillMaxWidth().background(
                                androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF203D70), Color(0xFF29204F), Color(0xFF111A30)))
                            ).padding(20.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Surface(color = Color(0xFF293E68), shape = RoundedCornerShape(50.dp)) {
                                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.AutoAwesome, null, tint = cyan, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("INTELIGÊNCIA ARTIFICIAL", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        }
                                    }
                                    Text("Olá! Vamos criar\\nalgo incrível?", color = Color.White, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
                                    Text("Converse, pesquise na internet, analise imagens e transforme suas ideias em projetos.", color = Color(0xFFD2D9EA), fontSize = 13.sp, lineHeight = 19.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Button(onClick = { input = "Quero conhecer tudo que você pode fazer." }, colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color(0xFF071426)), shape = RoundedCornerShape(14.dp)) {
                                            Text("Começar agora", fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.width(5.dp))
                                            Icon(Icons.Default.ArrowForward, null, modifier = Modifier.size(16.dp))
                                        }
                                        Box(Modifier.size(76.dp).background(Color(0x3320C7FF), CircleShape), contentAlignment = Alignment.Center) {
                                            Box(Modifier.size(58.dp).background(Color(0x338B5CFF), CircleShape), contentAlignment = Alignment.Center) {
                                                Icon(Icons.Default.SmartToy, "Robô da Doping AI", tint = Color.White, modifier = Modifier.size(39.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("O que você precisa hoje?", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { selectedTab = "Explorar" }) { Text("Ver tudo", color = cyan, fontSize = 12.sp) }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(
                                Triple("Pesquisar na web", "Encontre informações e fontes atuais", "research"),
                                Triple("Criar uma imagem", "Gere imagens a partir de texto", "image"),
                                Triple("Analisar uma foto", "Envie uma imagem para entender", "vision"),
                                Triple("Criar site ou aplicativo", "Comece um projeto com IA", "app")
                            ).chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { (label, subtitle, mode) ->
                                        Card(
                                            onClick = { toolMode = mode; notice = "Modo selecionado: $label" },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(20.dp),
                                            colors = CardDefaults.cardColors(containerColor = surface)
                                        ) {
                                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Surface(color = Color(0xFF24345B), shape = RoundedCornerShape(12.dp), modifier = Modifier.size(36.dp)) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(when(mode) { "research" -> Icons.Default.Search; "image" -> Icons.Default.Image; "vision" -> Icons.Default.Visibility; else -> Icons.Default.Code }, null, tint = cyan, modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                                Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Text(subtitle, color = Color.LightGray, fontSize = 10.sp, lineHeight = 14.sp)
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    item {
                        Card(
                            onClick = { selectedTab = "Explorar" },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF171D35))
                        ) {
                            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Extension, null, tint = accent, modifier = Modifier.size(25.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Conecte seus aplicativos", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("Google Drive, Notion e GitHub", color = Color.LightGray, fontSize = 11.sp)
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = cyan)
                            }
                        }
                    }
                    item {
                        Text("Dica: toque no campo abaixo para conversar ou use os atalhos para começar.", color = Color(0xFF8995AC), fontSize = 11.sp)
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(messages) { msg ->
                        if (msg.role == "user") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Surface(color = Color(0xFF30343A), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth(0.88f)) {
                                    Text(msg.content, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp), lineHeight = 22.sp)
                                }
                            }
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(color = surface2, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.AutoAwesome, null, tint = accent, modifier = Modifier.size(17.dp)) }
                                    }
                                    Spacer(Modifier.width(9.dp))
                                    Text("Doping AI", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(msg.content, color = Color(0xFFE5E7EB), lineHeight = 23.sp, fontSize = 15.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onSpeak(msg.content, voiceRate, voicePitch) }) {
                                        Icon(Icons.Default.VolumeUp, null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ouvir")
                                    }
                                    TextButton(onClick = { onShare(msg.content) }) {
                                        Icon(Icons.Default.Share, null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Compartilhar")
                                    }
                                }
                            }
                        }
                    }
                    if (busy) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                                CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp, color = accent)
                                Spacer(Modifier.width(10.dp))
                                Text("Preparando uma resposta...", color = Color.LightGray, fontSize = 13.sp)
                            }
                        }
                    }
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


private fun startConnector(provider: String, userId: String): String {
    val request = Request.Builder().url(API_BASE + "/api/connect/" + provider + "/start").header("x-doping-user", userId).get().build()
    http.newCall(request).execute().use { response ->
        val body=response.body?.string().orEmpty(); val obj=JSONObject(body)
        if(!response.isSuccessful) throw IllegalStateException(obj.optString("error","Falha ao iniciar OAuth."))
        return obj.optString("authorizationUrl").takeIf { it.startsWith("https://") } ?: throw IllegalStateException("O servidor não retornou um endereço de autorização válido.")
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
