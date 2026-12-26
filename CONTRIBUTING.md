# Build and test KSE

Run the Gradle wrapper from a checkout with JDK 21. Set `ANDROID_HOME`
to an SDK with platform 37. Gradle also configures the Android project
when selecting an engine task. The Java target is 17.

| Change | First check |
|---|---|
| Java API, resource preparation or provider | `./gradlew :engine:test` |
| One engine test | `./gradlew :engine:test --tests '*KernelResourcesFdtTest'` |
| Main JAR for a separate consumer | `./gradlew :engine:publishAllPublicationsToStagingRepository` |

Use [the local repository setup](README.md#consumer-requirements) to test
the staged JAR from another project. Module tasks leave unrelated artifacts
in place. Check the version and artifact you actually resolved.

## Platform builds in this checkout

The Android AAR bundles arm64-v8a native code. Install NDK 30.0.16248370
and CMake 3.22.1. The JVM decoder build requires macOS arm64 and a native
toolchain. See [module boundaries](docs/reference/module-boundaries.md)
before changing shared code.

The root `./gradlew publishAllPublicationsToStagingRepository` clears the
local staging directory and rebuilds the entire set, including both native
targets. Run it only when testing that set. Local staging does not publish
to Central or establish that a signed release is ready.

For a change to a public method, include a caller example and a test for
the failure path. Keep file moves separate from behavior changes. See
[engineering practices](docs/development/engineering-standards.md).

## Verify a consumer change

After staging the modules you changed, run the relevant checks from the root.

| Change | Check |
|---|---|
| Tutorial or shared lookup code | `./gradlew -q -p samples/first-symbol/java run` should print `0x1020`. |
| Android sample or shared adapter | `./gradlew -p samples/first-symbol/android lintDebug assembleDebug` checks API usage and builds the APK. |
| Public Java documentation | `./gradlew :engine:javadoc` generates local API documentation under `engine/build/docs/javadoc/` in a built checkout. |

Both builds compile [ImageQueries.java](samples/first-symbol/common/example/ImageQueries.java).
Keep its methods in sync with the Image reuse and initialized data guides.
The launcher only runs First Symbol. Compiling these methods checks signatures,
not the contents of an arbitrary boot image.

Lint checks API availability against the sample's minimum SDK. It cannot
establish behavior on a device. For runtime checks, follow the
[installation steps](docs/tutorials/android.md#run-the-bundled-app).
