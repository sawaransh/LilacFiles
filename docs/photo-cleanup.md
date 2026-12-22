# Photo cleanup on Android and desktop

[PhotoMatcher](../app/src/main/java/in/sawaransh/lilacfiles/PhotoMatcher.java) is a Java 11 source file with no Android imports. The Android app uses it for two different kinds of review. It never changes files.

## Exact copies

Feed the index a file identifier and its size. A unique size requires no file contents. When sizes repeat, the Android adapter compares a checksum of the first 8 KiB, then computes the full SHA-256 digest for candidates. A matching prefix alone cannot create a pair. A confirmed pair can appear immediately, without waiting for the entire scan.

Names and folders influence which copy Lilac suggests keeping. They do not determine whether two files match. A changed timestamp or size invalidates the snapshot. The Android deletion worker checks the contents of both files again, rejects a starred removal and requires a survivor outside the removal set. It records a restore path before moving each file to the Bin.

## Similar photos

The platform supplies a 9 × 8 RGB thumbnail and aspect ratio. The matcher compares shape, brightness differences and colour distance against a group anchor. An image can resemble another without being a copy. Similarity always needs review. This method may miss crops or rotations and can group different shots with similar colours.

## Reusing the engine

Run the [desktop JVM test](../tests/PhotoMatcherTest.java) from the repository root with a JDK.

```sh
mkdir -p build/matcher
javac --release 11 -d build/matcher app/src/main/java/in/sawaransh/lilacfiles/PhotoMatcher.java tests/PhotoMatcherTest.java
java -ea -cp build/matcher in.sawaransh.lilacfiles.PhotoMatcherTest
```

A desktop app could reuse the matcher in the same Java package on Windows, macOS and Linux. The test uses synthetic identifiers and fingerprints to exercise the index without filesystem timing assumptions. Android tests also run the exact comparison against real files sharing an identical prefix.

For a desktop release, implement a file adapter for each platform. Normalize orientation and colour before sampling, skip symlinks and repeated filesystem identities, and preserve originals on disconnected volumes. Show the full path and volume of each keeper. Revalidate the pair immediately before moving anything to the native trash. Disable removal on volumes without a reversible operation. Keep a local restore record and test interruption, permission loss and name collisions on each OS. A desktop UI and those adapters remain future work.
