package com.serra.ai

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private data class ChatMessage(val role: String, var text: String)
    private data class ChatSession(
        val id: String,
        var title: String,
        val messages: MutableList<ChatMessage> = mutableListOf()
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val sessions = mutableListOf<ChatSession>()
    private var activeId: String = ""
    private var busy = false

    private lateinit var status: TextView
    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var drawer: LinearLayout
    private lateinit var drawerItems: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var modelButton: Button

    companion object {
        private const val PICK_MODEL = 4102
        private const val PREFS = "serra_settings"
        private const val MODEL_PATH = "model_path"
        private const val CHATS_KEY = "saved_chats_v2"
        private const val ACTIVE_KEY = "active_chat_id"
        private const val MODEL_LOAD_PENDING = "model_load_pending"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(13, 15, 22)
        window.navigationBarColor = Color.rgb(13, 15, 22)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        loadSessions()
        if (sessions.isEmpty()) createSession(false)
        if (sessions.none { it.id == activeId }) activeId = sessions.first().id
        buildInterface()
        renderChat()
        refreshDrawer()
        // Do not force-open the keyboard during native model initialization.
        // On memory-constrained devices this can add pressure while LiteRT-LM loads.

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedPath = prefs.getString(MODEL_PATH, null)
        val previousLoadCrashed = prefs.getBoolean(MODEL_LOAD_PENDING, false)
        if (previousLoadCrashed) {
            // A native crash cannot be caught by Kotlin. Keep the saved model path and
            // stop automatic reload loops; the user can deliberately select/retry it.
            prefs.edit().putBoolean(MODEL_LOAD_PENDING, false).commit()
            modelButton.text = "Choose / Retry Gemma 3 1B model"
            setStatus(if (savedPath != null && File(savedPath).isFile)
                "Previous model load stopped safely • Your model file is still saved. Tap Choose / Retry to try again."
                else "Previous model load stopped safely • Choose Gemma 3 1B model.")
            addWelcomeIfEmpty()
        } else if (savedPath != null && File(savedPath).isFile) {
            modelButton.text = "Gemma model saved • Loading..."
            prefs.edit().putBoolean(MODEL_LOAD_PENDING, true).commit()
            setStatus("Saved Gemma model mil gaya • Loading...")
            worker.execute { loadModel(File(savedPath), true) }
        } else {
            setStatus("Offline AI • Pehle Gemma 3 1B model select karo")
            addWelcomeIfEmpty()
        }
    }

    private fun buildInterface() {
        val frame = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(13, 15, 22))
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(13, 15, 22))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        val menu = textButton("☰", 25) { drawer.visibility = if (drawer.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        top.addView(menu, LinearLayout.LayoutParams(dp(48), dp(48)))
        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.serra_avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(35, 40, 55))
            }
            clipToOutline = true
            contentDescription = "Serra AI profile picture"
        }
        top.addView(avatar, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            rightMargin = dp(10)
        })
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "Serra AI"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        status = TextView(this).apply {
            text = "Offline AI"
            textSize = 11f
            setTextColor(Color.rgb(160, 170, 190))
        }
        brand.addView(status)
        top.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(textButton("+", 25) { newChat() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        content.addView(top)

        modelButton = Button(this).apply {
            text = "Choose Gemma 3 1B model"
            isAllCaps = false
            setOnClickListener { chooseModelFile() }
        }
        content.addView(modelButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(12), dp(2), dp(12), dp(6)) })

        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(chat)
        content.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val composerWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(Color.rgb(18, 21, 31))
        }
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        input = EditText(this).apply {
            hint = "Message Serra AI..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 16f
            minLines = 1
            maxLines = 5
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(Color.rgb(35, 40, 55))
        }
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sendButton = Button(this).apply {
            text = "Send"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { sendMessage() }
        }
        composer.addView(sendButton, LinearLayout.LayoutParams(dp(78), dp(50)).apply {
            leftMargin = dp(6)
        })
        composerWrap.addView(composer)
        composerWrap.addView(TextView(this).apply {
            text = "Gemma 3 1B • Offline on your device"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(125, 135, 155))
            setPadding(0, dp(5), 0, 0)
        })
        content.addView(composerWrap)
        frame.addView(content)

        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(20), dp(10), dp(12))
            setBackgroundColor(Color.rgb(22, 26, 38))
            visibility = View.GONE
            elevation = dp(12).toFloat()
        }
        drawer.addView(TextView(this).apply {
            text = "Serra AI"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(16))
        })
        drawer.addView(textButton("＋  New chat", 16) { newChat(); drawer.visibility = View.GONE })
        drawer.addView(textButton("Chats", 14) {}, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ))
        val drawerScroll = ScrollView(this)
        drawerItems = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        drawerScroll.addView(drawerItems)
        drawer.addView(drawerScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        drawer.addView(textButton("⚙  Settings / Model", 15) {
            chooseModelFile()
            drawer.visibility = View.GONE
        })
        frame.addView(drawer, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.78f).toInt(),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.START
        ))
        setContentView(frame)
    }

    private fun textButton(label: String, size: Int, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = size.toFloat()
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { action() }
        }

    private fun createSession(save: Boolean = true): ChatSession {
        val s = ChatSession(UUID.randomUUID().toString(), "New chat")
        sessions.add(0, s)
        activeId = s.id
        if (save) persistSessions()
        return s
    }

    private fun activeSession(): ChatSession =
        sessions.firstOrNull { it.id == activeId } ?: createSession()

    private fun newChat() {
        if (busy) {
            setStatus("Pehle current reply complete hone do.")
            return
        }
        val newSession = createSession()
        chat.removeAllViews()
        addWelcomeIfEmpty()
        refreshDrawer()
        // Never create/close a LiteRT conversation from the UI thread.
        // If the model is not ready yet, keep the new chat empty; loading will
        // finish independently and the next message can use a fresh session.
        if (engine == null) {
            conversation = null
            setStatus("New chat ready • Gemma model load/select karo.")
            return
        }
        worker.execute {
            var fresh: Conversation? = null
            try {
                try { conversation?.close() } catch (_: Exception) {}
                conversation = null
                fresh = engine?.createConversation(conversationConfig())
                if (activeId == newSession.id) {
                    conversation = fresh
                    mainHandler.post { setStatus(if (fresh != null) "Gemma 3 1B ready • Offline CPU" else "Model load karo") }
                } else {
                    try { fresh?.close() } catch (_: Exception) {}
                }
            } catch (e: Exception) {
                try { fresh?.close() } catch (_: Exception) {}
                mainHandler.post { setStatus("New chat start nahi hui: " + (e.message ?: "error")) }
            }
        }
    }

    private fun createConversationForActive() {
        try {
            val newConversation = engine?.createConversation(conversationConfig())
            conversation = newConversation
            mainHandler.post { setStatus(if (newConversation != null) "Gemma 3 1B ready • Offline CPU" else "Model load karo") }
        } catch (e: Exception) {
            setStatus("Chat start nahi hui: ${e.message}")
        }
    }

    private fun modelPrompt(text: String): String =
        "IMPORTANT RESPONSE LANGUAGE: Reply in simple Roman Hinglish (Hindi written using English letters). " +
        "Do not answer in English unless the user explicitly asks for English. Answer the exact question directly. " +
        "USER MESSAGE: " + text

    private fun conversationConfig() = ConversationConfig(
        systemInstruction = Contents.of(
            "You are Serra AI, a helpful offline assistant. " +
            "Reply in the SAME language as the user's latest message. " +
            "If the user writes Hindi in Roman letters, reply in simple Roman Hinglish. Do not switch to English unless asked. " +
            "Answer the exact question first; never use generic filler when a direct answer is possible. " +
            "Do not mention the date unless the user asks for it. " +
            "Keep answers short, clear, relevant and complete. If unsure, say so honestly."
        ),
        samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.3)
    )

    private fun chooseModelFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, PICK_MODEL)
    }

    @Deprecated("Kept for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_MODEL && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            setStatus("Model copy ho raha hai...")
            sendButton.isEnabled = false
            worker.execute {
                try {
                    val modelFile = File(filesDir, "gemma-model.litertlm")
                    val tempFile = File(filesDir, "gemma-model.importing")
                    try {
                        contentResolver.openInputStream(uri).use { source ->
                            requireNotNull(source) { "Selected file open nahi hui." }
                            FileOutputStream(tempFile).use { target -> source.copyTo(target) }
                        }
                        require(tempFile.length() > 10_000_000L) { "Valid .litertlm model select karo." }
                        // Replace the old model only after the new copy is complete.
                        if (modelFile.exists() && !modelFile.delete()) throw IllegalStateException("Purani model file replace nahi hui.")
                        if (!tempFile.renameTo(modelFile)) throw IllegalStateException("Model file save nahi ho paayi.")
                    } finally {
                        if (tempFile.exists()) tempFile.delete()
                    }
                    modelButton.text = "Gemma model copied • Loading..."
                    // Persist a crash marker before entering native LiteRT-LM initialization.
                    // If native code crashes, next launch must stay in safe mode instead of auto-retrying.
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(MODEL_PATH, modelFile.absolutePath)
                        .putBoolean(MODEL_LOAD_PENDING, true)
                        .commit()
                    loadModel(modelFile, false)
                } catch (e: Exception) {
                    setStatus("Model error: ${e.message}")
                }
            }
        }
    }

    private fun loadModel(file: File, restoreConversation: Boolean) {
        try {
            mainHandler.post { setStatus("Gemma model load ho raha hai...") }
            try { conversation?.close() } catch (_: Exception) {}
            try { engine?.close() } catch (_: Exception) {}
            conversation = null
            engine = null
            val newEngine = Engine(
                EngineConfig(
                    modelPath = file.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = cacheDir.absolutePath
                )
            ).also { it.initialize() }
            engine = newEngine
            val newConversation = newEngine.createConversation(conversationConfig())
            conversation = newConversation

            // Rebuild model context from this chat's saved user turns after app restart.
            if (restoreConversation) {
                val history = activeSession().messages.filter { it.role == "user" }.map { it.text }
                for (prompt in history) {
                    runBlocking { newConversation.sendMessageAsync(modelPrompt(prompt)).collect { } }
                }
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(MODEL_LOAD_PENDING, false).commit()
            mainHandler.post {
                setStatus("Gemma 3 1B ready • Offline CPU mode")
                sendButton.isEnabled = true
                if (activeSession().messages.isEmpty()) addWelcomeIfEmpty()
            }
        } catch (e: Exception) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(MODEL_LOAD_PENDING, false).commit()
            setStatus("Model load nahi hua: ${e.message ?: "unknown error"}")
            mainHandler.post { sendButton.isEnabled = false }
        }
    }

    private fun sendMessage() {
        val prompt = input.text.toString().trim()
        if (prompt.isEmpty() || busy) return
        if (conversation == null) {
            setStatus("Pehle Gemma 3 1B model select karo.")
            return
        }
        input.text.clear()
        busy = true
        sendButton.isEnabled = false
        val session = activeSession()
        if (session.messages.isEmpty()) session.title = prompt.take(32)
        session.messages.add(ChatMessage("user", prompt))
        val answer = ChatMessage("assistant", "")
        session.messages.add(answer)
        persistSessions()
        renderChat()
        val answerView = chat.getChildAt(chat.childCount - 1) as? TextView
        setStatus("Serra AI soch raha hai...")
        worker.execute {
            try {
                val activeConversation = conversation ?: throw IllegalStateException("Model ready nahi hai.")
                runBlocking {
                    activeConversation.sendMessageAsync(modelPrompt(prompt)).collect { part ->
                        val piece = part.toString()
                        if (piece.isNotEmpty()) {
                            answer.text += piece
                            persistSessions()
                            mainHandler.post {
                                answerView?.text = answer.text
                                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
                            }
                        }
                    }
                }
                mainHandler.post {
                    busy = false
                    sendButton.isEnabled = true
                    setStatus("Gemma 3 1B ready • Offline CPU mode")
                    persistSessions()
                    refreshDrawer()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    busy = false
                    sendButton.isEnabled = true
                    answer.text = answer.text.ifBlank { "Sorry, reply generate nahi ho paya. Dobara try karo." }
                    answerView?.text = answer.text
                    setStatus("Reply error: ${e.message ?: "unknown error"}")
                    persistSessions()
                }
            }
        }
    }

    private fun addWelcomeIfEmpty() {
        if (activeSession().messages.isEmpty()) {
            val welcome = TextView(this).apply {
                text = "Namaste! Main Serra AI hoon.\n\nMain tumhari offline assistant hoon. Kuch bhi poochho."
                textSize = 17f
                setTextColor(Color.rgb(220, 225, 238))
                setPadding(dp(16), dp(18), dp(16), dp(18))
                setBackgroundColor(Color.rgb(24, 29, 42))
            }
            chat.addView(welcome)
        }
    }

    private fun renderChat() {
        chat.removeAllViews()
        val s = activeSession()
        if (s.messages.isEmpty()) addWelcomeIfEmpty()
        s.messages.forEach { msg ->
            val view = TextView(this).apply {
                text = msg.text
                textSize = 16f
                setTextColor(if (msg.role == "user") Color.WHITE else Color.rgb(225, 230, 242))
                setPadding(dp(15), dp(12), dp(15), dp(12))
                setBackgroundColor(if (msg.role == "user") Color.rgb(37, 48, 68) else Color.rgb(24, 29, 42))
            }
            chat.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun refreshDrawer() {
        if (!::drawerItems.isInitialized) return
        drawerItems.removeAllViews()
        sessions.forEach { session ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(if (session.id == activeId) Color.rgb(43, 50, 68) else Color.TRANSPARENT)
            }
            val title = TextView(this).apply {
                text = session.title
                textSize = 14f
                maxLines = 1
                setTextColor(Color.WHITE)
                setPadding(dp(10), dp(13), dp(4), dp(13))
                setOnClickListener { switchSession(session.id) }
            }
            row.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val del = TextView(this).apply {
                text = "×"
                textSize = 22f
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { deleteSession(session.id) }
            }
            row.addView(del)
            drawerItems.addView(row)
        }
    }

    private fun switchSession(id: String) {
        if (busy) {
            setStatus("Current reply complete hone do.")
            return
        }
        activeId = id
        persistSessions()
        renderChat()
        refreshDrawer()
        drawer.visibility = View.GONE
        val targetSession = sessions.firstOrNull { it.id == id } ?: return
        if (engine != null) {
            worker.execute {
                try {
                    try { conversation?.close() } catch (_: Exception) {}
                    conversation = null
                    val c = engine?.createConversation(conversationConfig())
                    val prompts = targetSession.messages.filter { it.role == "user" }.map { it.text }
                    if (c != null) for (p in prompts) runBlocking { c.sendMessageAsync(modelPrompt(p)).collect { } }
                    if (activeId == id) conversation = c else try { c?.close() } catch (_: Exception) {}
                } catch (e: Exception) { setStatus("Chat restore error: ${e.message}") }
            }
        }
    }

    private fun deleteSession(id: String) {
        if (busy) return
        sessions.removeAll { it.id == id }
        if (sessions.isEmpty()) createSession(false)
        if (activeId == id) {
            activeId = sessions.first().id
            if (engine != null) worker.execute { createConversationForActive() }
            renderChat()
        }
        persistSessions()
        refreshDrawer()
    }

    private fun loadSessions() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        activeId = prefs.getString(ACTIVE_KEY, "") ?: ""
        try {
            val array = JSONArray(prefs.getString(CHATS_KEY, "[]") ?: "[]")
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val s = ChatSession(obj.optString("id"), obj.optString("title", "Chat"))
                val msgs = obj.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until msgs.length()) {
                    val m = msgs.getJSONObject(j)
                    s.messages.add(ChatMessage(m.optString("role"), m.optString("text")))
                }
                sessions.add(s)
            }
        } catch (_: Exception) { sessions.clear() }
    }

    private fun persistSessions() {
        try {
            val array = JSONArray()
            sessions.forEach { s ->
                val obj = JSONObject().put("id", s.id).put("title", s.title)
                val msgs = JSONArray()
                s.messages.forEach { msgs.put(JSONObject().put("role", it.role).put("text", it.text)) }
                obj.put("messages", msgs)
                array.put(obj)
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(CHATS_KEY, array.toString())
                .putString(ACTIVE_KEY, activeId)
                .apply()
        } catch (_: Exception) {}
    }

    private fun setStatus(message: String) {
        if (::status.isInitialized) mainHandler.post { status.text = message }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        persistSessions()
        worker.execute {
            try { conversation?.close() } catch (_: Exception) {}
            try { engine?.close() } catch (_: Exception) {}
            conversation = null
            engine = null
        }
        worker.shutdown()
        super.onDestroy()
    }
}
