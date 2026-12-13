package com.doping.ai

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
            onSpeak = { text -> tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "doping-answer") },
            onVoice = { launchVoice() }
        ) }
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
private fun DopingApp(onSpeak: (String) -> Unit, onVoice: () -> Unit) {
    val navy = Color(0xFF10131A); val panel = Color(0xFF1B202B); val blue = Color(0xFF9BB8FF)
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var autoSpeak by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf("pollinations") }
    val scope = rememberCoroutineScope()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) onVoice() else notice = "Permissão do microfone negada. Ative-a nas configurações do Android." }
    val listState = rememberLazyListState()
    val voiceText by MainActivity.voiceResult
    LaunchedEffect(voiceText) { if (voiceText.isNotBlank()) { input = (input + " " + voiceText).trim(); MainActivity.voiceResult.value = "" } }
    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    MaterialTheme(colorScheme = darkColorScheme(primary = blue, background = navy, surface = panel)) {
        Scaffold(containerColor = navy, topBar = {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically) { Surface(color = blue, shape = CircleShape, modifier = Modifier.size(34.dp)) { Box(contentAlignment = Alignment.Center) { Text("D", color = navy, fontWeight = FontWeight.Bold) } }; Spacer(Modifier.width(10.dp)); Column { Text("Doping AI", fontWeight = FontWeight.Bold); Text("Assistente inteligente", fontSize = 11.sp, color = Color.LightGray) } } },
                actions = { IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Tune, "Configurações", tint = Color.White) }; IconButton(onClick = { messages = emptyList(); notice = "Nova conversa iniciada." }) { Icon(Icons.Default.Add, "Nova conversa", tint = Color.White) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = navy)
            )
        }, bottomBar = {
            Column(Modifier.background(navy).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (notice.isNotBlank()) { Text(notice, color = blue, fontSize = 12.sp); Spacer(Modifier.height(5.dp)) }
                Surface(color = panel, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Pergunte qualquer coisa…", color = Color.Gray) }, minLines = 1, maxLines = 5, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent, focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Row { IconButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }) { Icon(Icons.Default.Mic, "Falar", tint = blue) }; IconButton(onClick = { notice = "Anexos e câmera serão habilitados na próxima etapa nativa." }) { Icon(Icons.Default.AttachFile, "Anexar", tint = Color.LightGray) } }
                            FilledIconButton(onClick = {
                                val question = input.trim()
                                if (question.isNotEmpty() && !busy) {
                                    val updated = messages + ChatMessage("user", question); messages = updated; input = ""; busy = true; notice = ""
                                    scope.launch {
                                        try {
                                            val answer = withContext(Dispatchers.IO) { requestChat(updated, provider) }
                                            messages = updated + ChatMessage("assistant", answer)
                                            if (autoSpeak) onSpeak(answer)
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
                    Spacer(Modifier.height(18.dp))
                    Text("Provedor de IA", color = Color.White)
                    listOf("pollinations" to "IA gratuita automática", "gemini" to "Gemini (chave no servidor)", "openai" to "OpenAI (chave no servidor)").forEach { (id, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = provider == id, onClick = { provider = id }); Text(label, color = Color.White) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it }); Spacer(Modifier.width(8.dp)); Text("Ler respostas em voz alta", color = Color.White) }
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
                                    if (msg.role == "assistant") TextButton(onClick = { onSpeak(msg.content) }) { Icon(Icons.Default.VolumeUp, null); Text("Ouvir") }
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

private fun requestChat(history: List<ChatMessage>, provider: String): String {
    val arr = JSONArray()
    history.takeLast(20).forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) }
    val payload = JSONObject().put("provider", provider).put("system", "Você é Doping AI. Responda sempre em português brasileiro, com clareza e precisão.").put("messages", arr)
    val request = Request.Builder().url("$API_BASE/api/chat").post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
    http.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException(JSONObject(body).optString("error", "Erro do servidor HTTP ${response.code}."))
        return JSONObject(body).optString("answer", "O servidor retornou uma resposta vazia.")
    }
}
