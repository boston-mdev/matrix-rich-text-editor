all: android

# The gradle plugin will take care of building the bindings too
android: targets-android
	cd platforms/android && \
		./gradlew :library:generateDebugKotlinBindings && \
		./gradlew :library:generateReleaseKotlinBindings && \
		./gradlew assembleRelease
		
	rm -rf ../viptalk-android-x/libraries/textcomposer/lib/library.aar
	cp platforms/android/library/build/outputs/aar/library-release.aar ../viptalk-android-x/libraries/textcomposer/lib/library.aar
	@echo "Installed Android library - DONE"
	@echo ""
	rm -rf ../viptalk-android-x/libraries/textcomposer/lib/library-compose.aar
	cp platforms/android/library-compose/build/outputs/aar/library-compose-release.aar ../viptalk-android-x/libraries/textcomposer/lib/library-compose.aar
	@echo "Installed Android library compose - DONE"

android-bindings: android-bindings-armv7 android-bindings-aarch64 android-bindings-x86_64

android-bindings-armv7:
	cd bindings/wysiwyg-ffi && \
		cargo ndk build --release --target armv7-linux-androideabi && \
		cd ../.. && \
		mkdir -p platforms/android/library/jniLibs/armeabi-v7a && \
		cp target/armv7-linux-androideabi/release/libuniffi_wysiwyg_composer.so platforms/android/library/jniLibs/armeabi-v7a/

android-bindings-aarch64:
	cd bindings/wysiwyg-ffi && \
		cargo ndk build --release --target aarch64-linux-android && \
		cd ../.. && \
		mkdir -p platforms/android/library/jniLibs/arm64-v8a/ && \
		cp target/aarch64-linux-android/release/libuniffi_wysiwyg_composer.so platforms/android/library/jniLibs/arm64-v8a/

android-bindings-x86_64:
	cd bindings/wysiwyg-ffi && \
		cargo ndk build --release --target x86_64-linux-android && \
		cd ../.. && \
		mkdir -p platforms/android/library/jniLibs/x86_64/ && \
		cp target/x86_64-linux-android/release/libuniffi_wysiwyg_composer.so platforms/android/library/jniLibs/x86_64/

ios: targets-ios
	@sh build_xcframework.sh

web:
	cd bindings/wysiwyg-wasm && \
	yarn && \
	yarn build
	cd platforms/web && yarn && yarn build

web-format:
	cd platforms/web && \
	yarn prettier --write .

targets-android:
	rustup target add aarch64-linux-android
	rustup target add x86_64-linux-android
	rustup target add i686-linux-android
	rustup target add armv7-linux-androideabi
	cargo install cargo-ndk@4.1.2

targets-ios:
	rustup target add aarch64-apple-ios
	rustup target add aarch64-apple-ios-sim
	rustup target add x86_64-apple-ios

clean:
	cargo clean
	rm -rf bindings/wysiwyg-wasm/node_modules
	rm -rf bindings/wysiwyg-wasm/pkg
	rm -rf bindings/wysiwyg-ffi/src/generated
	rm -rf platforms/android/out
	cd platforms/android && ./gradlew clean

test:
	cargo test
	cd platforms/web && yarn tsc && yarn test

coverage:
	@echo "Requires `rustup component add llvm-tools-preview`"
	@echo "Requires `cargo install cargo-llvm-cov`"
	cargo llvm-cov --open

gen-ffi:
	cargo uniffi-bindgen generate bindings/wysiwyg-ffi/src/wysiwyg_composer.udl --language kotlin --out-dir platforms/android/library/build/generated/source/uniffi/release/java
	cargo uniffi-bindgen generate bindings/wysiwyg-ffi/src/wysiwyg_composer.udl --language kotlin --out-dir platforms/android/library/build/generated/source/uniffi/release/java


install:
	rm -rf ../viptalk-android-x/libraries/textcomposer/lib/library.aar
	cp platforms/android/library/build/outputs/aar/library-release.aar ../viptalk-android-x/libraries/textcomposer/lib/library.aar
	@echo "Installed Android library - DONE"
	@echo ""
	rm -rf ../viptalk-android-x/libraries/textcomposer/lib/library-compose.aar
	cp platforms/android/library-compose/build/outputs/aar/library-compose-release.aar ../viptalk-android-x/libraries/textcomposer/lib/library-compose.aar
	@echo "Installed Android library compose - DONE"