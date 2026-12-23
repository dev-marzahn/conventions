plugins {
    id("conventions.android-app")
}

android {
    namespace = "dev.marzahn.conventions.androidapk"

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
        }
    }
}
