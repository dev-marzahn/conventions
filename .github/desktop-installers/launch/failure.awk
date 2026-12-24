BEGIN {
  the_check_itself = "the check could not look at the app's first screen"
  uncaught = "Exception in thread \"[^\"]*\" "
  thrown_by_the_handler = "^Exception: .* thrown from the UncaughtExceptionHandler"
  linkage_errors = "LinkageError|VerifyError|ClassFormatError|UnsupportedClassVersionError|ClassCircularityError"
  linkage_errors = linkage_errors "|IncompatibleClassChangeError|AbstractMethodError|IllegalAccessError|InstantiationError"
  linkage_errors = linkage_errors "|NoSuchFieldError|NoSuchMethodError|NoClassDefFoundError|UnsatisfiedLinkError"
  linkage_errors = linkage_errors "|ExceptionInInitializerError|BootstrapMethodError|reflect\\.GenericSignatureFormatError"
  linkage = "java\\.lang\\.(" linkage_errors ")(:|[ \t]|$)"
}

{ sub(/\r$/, "") }

match($0, the_check_itself) {
  print substr($0, RSTART, RLENGTH)
  exit
}

match($0, uncaught) {
  print "the app failed: " substr($0, RSTART + RLENGTH)
  exit
}

$0 ~ thrown_by_the_handler {
  sub(/^Exception: /, "")
  print "the app failed: " $0
  exit
}

match($0, linkage) {
  print "the app failed: " substr($0, RSTART)
  exit
}
