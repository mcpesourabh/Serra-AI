package com.serra.ai

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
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
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    private lateinit var status: TextView
    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendButton: Button

    companion object {
        private const val PICK_MODEL = 4102
        private const val PREFS = "serra_settings"
        private const val MODEL_PATH = "model_path"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(13, 15, 22)
        window.navigationBarColor = Color.rgb(13, 15, 22)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(13, 15, 22))
        }

        val heading = TextView(this).apply {
            text = "Serra AI"
            textSize = 27f
            setTextColor(Color.WHITE)
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        root.addView(heading)

        status = TextView(this).apply {
            text = "Offline AI: pehle model select karo"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(dp(4), dp(4), dp(4), dp(10))
        }
        root.addView(status)

        val chooseModel = Button(this).apply {
            text = "Choose Gemma .litertlm model"
            setOnClickListener { chooseModelFile() }
        }
        root.addView(chooseModel)

        scroll = ScrollView(this).apply {
            isFillViewport = true
            setPadding(0, dp(8), 0, dp(8))
        }

        chat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(chat)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        addBubble(
            "Serra AI",
            "Namaste! Offline chat ke liye pehle Gemma .litertlm model file select karo."
        )

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        input = EditText(this).apply {
            hint = "Message Serra AI..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 16f
            minLines = 1
            maxLines = 4
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.rgb(28, 34, 49))
        }

        bottom.addView(
            input,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        sendButton = Button(this).apply {
            text = "Send"
            isEnabled = false
            setOnClickListener { sendMessage() }
        }

        bottom.addView(sendButton)
        root.addView(bottom)

        setContentView(root)

        val savedPath = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getString(MODEL_PATH, null)

        if (savedPath != null && File(savedPath).isFile) {
            setStatus("Saved model mil gaya. Loading...")
            worker.execute { loadModel(File(savedPath)) }
        }
    }

    private fun chooseModelFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        startActivityForResult(intent, PICK_MODEL)
    }

    @Deprecated("Deprecated by Android, retained for broad device compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == PICK_MODEL && resultCode == RESULT_OK) {
            val uri = data?.data ?: return

            setStatus("Model copy ho raha hai...")
            sendButton.isEnabled = false

            worker.execute {
                try {
                    val modelFile = File(filesDir, "gemma-model.litertlm")

                    contentResolver.openInputStream(uri).use { source ->
                        requireNotNull(source) {
                            "Selected file open nahi hui."
                        }

                        FileOutputStream(modelFile).use { target ->
                            source.copyTo(target)
                        }
                    }

                    require(modelFile.length() > 10_000_000L) {
                        "Ye model file nahi lag rahi. .litertlm model select karo."
                    }

                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(MODEL_PATH, modelFile.absolutePath)
                        .apply()

                    loadModel(modelFile)

                } catch (e: Exception) {
                    setStatus(
                        "Model copy error: ${e.message ?: "unknown error"}"
                    )
                }
            }
        }
    }

    private fun loadModel(file: File) {
        try {
            mainHandler.post {
                setStatus(
                    "Gemma model load ho raha hai. Pehli baar thoda time lagega."
                )
            }

            conversation?.close()
            conversation = null

            engine?.close()
            engine = null

            val newEngine = try {
                Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = Backend.GPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                ).also {
                    it.initialize()
                }

            } catch (_: Exception) {
                val cpuEngine = Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                )

                cpuEngine.initialize()
                cpuEngine
            }

            engine = newEngine

            conversation = newEngine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "You are Serra AI, a helpful personal offline assistant. " +
                        "Reply naturally in the language used by the user, especially simple Hinglish. " +
                        "Be clear, friendly, and concise."
                    ),
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.95,
                        temperature = 0.7
                    )
                )
            )

            mainHandler.post {
                setStatus("Gemma 3 1B ready • Offline mode")
                sendButton.isEnabled = true

                addBubble(
                    "Serra AI",
                    "Gemma model ready hai! Ab offline chat kar sakte ho."
                )
            }

        } catch (e: Exception) {
            mainHandler.post {
                setStatus(
                    "Model load nahi hua: ${e.message ?: "unknown error"}"
                )
                sendButton.isEnabled = false
            }
        }
    }

    private fun sendMessage() {
        val prompt = input.text.toString().trim()

        if (prompt.isEmpty() || conversation == null) return

        input.text.clear()
        sendButton.isEnabled = false

        addBubble("You", prompt)

        val answerView = addBubble("Serra AI", "")

        setStatus("Serra AI soch raha hai...")

        worker.execute {
            try {
                val activeConversation = conversation
                    ?: throw IllegalStateException("Pehle model load karo.")

                runBlocking {
                    activeConversation.sendMessageAsync(prompt).collect { part ->

                        // FIX: LiteRT-LM Message uses toString()
                        val piece = part.toString()

                        if (piece.isNotEmpty()) {
                            mainHandler.post {
                                answerView.append(piece)

                                scroll.post {
                                    scroll.fullScroll(
                                        ScrollView.FOCUS_DOWN
                                    )
                                }
                            }
                        }
                    }
                }

                mainHandler.post {
                    setStatus("Gemma 3 1B • Offline mode")
                    sendButton.isEnabled = true
                }

            } catch (e: Exception) {
                mainHandler.post {
                    answerView.append(
                        "\n\nError: ${e.message ?: "response failed"}"
                    )

                    setStatus("Reply error")
                    sendButton.isEnabled = true
                }
            }
        }
    }

    private fun addBubble(
        who: String,
        message: String
    ): TextView {

        val view = TextView(this).apply {
            text = if (message.isEmpty()) {
                "$who: "
            } else {
                "$who: $message"
            }

            textSize = 16f

            setTextColor(
                if (who == "You") {
                    Color.WHITE
                } else {
                    Color.rgb(220, 225, 238)
                }
            )

            setPadding(dp(12), dp(12), dp(12), dp(12))

            setBackgroundColor(
                if (who == "You") {
                    Color.rgb(37, 48, 68)
                } else {
                    Color.rgb(24, 29, 42)
                }
            )
        }

        chat.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        )

        scroll.post {
            scroll.fullScroll(ScrollView.FOCUS_DOWN)
        }

        return view
    }

    private fun setStatus(message: String) {
        if (::status.isInitialized) {
            mainHandler.post {
                status.text = message
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.execute {
            try {
                conversation?.close()
            } catch (_: Exception) {
            }

            try {
                engine?.close()
            } catch (_: Exception) {
            }

            conversation = null
            engine = null
        }

        worker.shutdown()
        super.onDestroy()
    }
}
