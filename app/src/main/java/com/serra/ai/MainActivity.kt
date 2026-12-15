package com.serra.ai

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.rgb(13, 15, 22))
        root.setPadding(16, 16, 16, 16)

        val title = TextView(this)
        title.text = "Serra AI"
        title.textSize = 26f
        title.setTextColor(Color.WHITE)
        title.setPadding(8, 16, 8, 20)
        root.addView(title)

        val chat = LinearLayout(this)
        chat.orientation = LinearLayout.VERTICAL

        val scroll = ScrollView(this)
        scroll.addView(chat)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val welcome = TextView(this)
        welcome.text = "Hello! Main Serra AI hoon. Kaise madad kar sakta hoon?"
        welcome.textSize = 17f
        welcome.setTextColor(Color.WHITE)
        welcome.setPadding(14, 14, 14, 14)
        chat.addView(welcome)

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL

        val input = EditText(this)
        input.hint = "Message Serra AI..."
        input.setTextColor(Color.WHITE)
        input.setHintTextColor(Color.GRAY)
        input.setSingleLine(true)

        bottom.addView(
            input,
            LinearLayout.LayoutParams(0, 55, 1f)
        )

        val send = Button(this)
        send.text = "Send"

        bottom.addView(send)
        root.addView(bottom)

        send.setOnClickListener {
            val message = input.text.toString().trim()

            if (message.isNotEmpty()) {
                val userMessage = TextView(this)
                userMessage.text = "You: $message"
                userMessage.textSize = 16f
                userMessage.setTextColor(Color.WHITE)
                userMessage.setPadding(10, 14, 10, 14)
                chat.addView(userMessage)

                val reply = TextView(this)
                reply.text = "Serra AI: AI model abhi connect nahi hua hai."
                reply.textSize = 15f
                reply.setTextColor(Color.LTGRAY)
                reply.setPadding(10, 14, 10, 14)
                chat.addView(reply)

                input.text.clear()
                scroll.post {
                    scroll.fullScroll(ScrollView.FOCUS_DOWN)
                }
            }
        }

        setContentView(root)
    }
}
