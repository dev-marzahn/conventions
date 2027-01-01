package dev.marzahn.conventions.r8andlinterror

import android.content.Context
import java.util.concurrent.Executor

fun mainExecutorOf(context: Context): Executor = context.mainExecutor
