package dev.marzahn.conventions.newapi

import android.content.Context
import java.util.concurrent.Executor

fun mainExecutorOf(context: Context): Executor = context.mainExecutor
