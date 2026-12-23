package dev.marzahn.conventions.releasebuild

import android.content.Context
import java.util.concurrent.Executor

fun mainExecutorOf(context: Context): Executor = context.mainExecutor
