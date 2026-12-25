function add(text) {
  line = prefix text
  if (line in added) return 0
  added[line] = 1
  lines[++count] = substr(line, 1, 300)
  return 1
}

function add_crash(text) {
  if (add(text)) last_crashed_pid = crashed_pid[count] = pid
}

{
  pid = $3
  tag = $6
  sub(/:$/, "", tag)
  message_start = index($0, ": ") + 2
  prefix = substr($0, 1, message_start - 1)
  message = substr($0, message_start)
}

(tag == "TestRunner" && message ~ /^(run started|run finished|started|finished|failed|assumption failed|ignored): /) ||
(tag == "AndroidTestOrchestrator" && message ~ /^AndroidTestOrchestrator has /) ||
(tag == "TestRunnable" && message ~ /remote test$/) ||
(tag == "OdoInstrResultPrinter" && message ~ /^Failed to (initialize|mark) test /) {
  add(message)
}

tag == "libc" && message ~ /^Fatal signal / { add_crash(message) }

tag != "AndroidRuntime" { next }

message ~ /^(\*\*\* )?FATAL EXCEPTION/ {
  add_crash(message)
  awaits_type[pid] = 1
  next
}

awaits_type[pid] && message ~ /^Process: / {
  add_crash(message)
  next
}

awaits_type[pid] || message ~ /^Caused by: / {
  match(message, /^(Caused by: )?[A-Za-z0-9_.$]+/)
  add_crash(substr(message, 1, RLENGTH))
  awaits_type[pid] = 0
  frames[pid] = 0
  next
}

message ~ /^\tat / && frames[pid]++ < 3 { add_crash(message) }

END {
  for (i = 1; i <= count && kept_lines < most_crash_lines; i++) {
    if ((i in crashed_pid) && crashed_pid[i] == last_crashed_pid) {
      kept[i] = 1
      kept_lines++
    }
  }
  for (i = count; i > 0 && kept_lines < most_lines; i--) {
    if (!(i in kept)) {
      kept[i] = 1
      kept_lines++
    }
  }
  for (i = 1; i <= count; i++) if (i in kept) print lines[i]
}
