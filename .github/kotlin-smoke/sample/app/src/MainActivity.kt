package dev.marzahn.conventions.kotlinsmoke

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import dev.marzahn.conventions.features.Features

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(!Features.CRASH_AT_START) { "Planted crash at start" }

        val freezesAtTheDoor = intent.getBooleanExtra("freezesAtTheDoor", false)
        val door = Button(this).apply {
            text = "Closed"
            isAllCaps = false
            gravity = Gravity.CENTER
            setOnClickListener {
                if (freezesAtTheDoor) Thread.sleep(Long.MAX_VALUE)
                text = "Open"
            }
        }
        setContentView(door)
    }
}
