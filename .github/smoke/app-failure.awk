function is_app(process) {
  return process == app || index(process, app ":") == 1
}

function open_trace(id) {
  current[id] = ++traces
}

function claim_trace(id, process) {
  if (is_app(process) && !failure) {
    failure = "crash"
    failed_trace = current[id]
  }
}

{
  pid = $3
  tag = $6
  sub(/:$/, "", tag)
  message = substr($0, index($0, ": ") + 2)
  id = tag " " pid
}

tag == "am_proc_start" {
  split(message, field, ",")
  if (is_app(field[4])) started = 1
}

tag == "am_anr" {
  split(message, field, ",")
  if (is_app(field[3]) && !failure) {
    failure = "anr"
    anr = message
  }
}

(tag == "AndroidRuntime" && message ~ /^FATAL EXCEPTION/) || (tag == "DEBUG" && message ~ /^\*\*\* \*\*\*/) {
  open_trace(id)
}

(tag == "AndroidRuntime" || tag == "DEBUG") && id in current {
  trace[current[id]] = trace[current[id]] message "\n"
}

tag == "AndroidRuntime" && message ~ /^Process: / {
  process = message
  sub(/^Process: /, "", process)
  sub(/, PID: .*/, "", process)
  claim_trace(id, process)
}

tag == "DEBUG" && message ~ />>> .* <<</ {
  process = message
  sub(/.*>>> /, "", process)
  sub(/ <<<.*/, "", process)
  claim_trace(id, process)
}

END {
  if (failure == "crash") printf "crash\n%s", trace[failed_trace]
  else if (failure == "anr") printf "anr\n%s\n", anr
  else if (!started) print "never-started"
}
