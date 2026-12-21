package in.sawaransh.lilacfiles;

/** A separate task for incoming audio. The playback service survives returning to the sender. */
public final class AttachmentPlayer extends Main {
  @Override
  void back() {
    finish();
  }
}
