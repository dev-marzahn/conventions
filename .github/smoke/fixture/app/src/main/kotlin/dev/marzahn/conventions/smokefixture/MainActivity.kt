package dev.marzahn.conventions.smokefixture

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(!BuildConfig.CRASHES_AT_START) { "Planted crash at start" }

        val door = Button(this).apply {
            text = "Closed"
            isAllCaps = false
            gravity = Gravity.CENTER
            setOnClickListener { text = "Open" }
        }
        setContentView(door)
    }
}
