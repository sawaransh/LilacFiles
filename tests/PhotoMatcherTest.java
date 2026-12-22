package in.sawaransh.lilacfiles;

import java.util.Arrays;

/** Runs on a desktop JVM, without android.jar or an emulator. */
public final class PhotoMatcherTest {
  public static void main(String[] args) throws Exception {
    PhotoMatcher<String> matcher = new PhotoMatcher<>();
    int[] reads = {0, 0};
    PhotoMatcher.Fingerprints<String> io =
        new PhotoMatcher.Fingerprints<String>() {
          public long prefix(String item) {
            reads[0]++;
            return item.charAt(0);
          }

          public String full(String item) {
            reads[1]++;
            return item.substring(0, 2);
          }
        };
    for (int i = 1; i <= 50000; i++) assert matcher.exact("xy" + i, i, io) == null;
    assert reads[0] == 0 && reads[1] == 0;
    assert matcher.exact("ab1", 25, io) == null;
    assert reads[1] == 0;
    assert matcher.exact("ac2", 25, io) == null;
    assert "ac2".equals(matcher.exact("ac3", 25, io));
    assert "ab1".equals(matcher.exact("ab4", 25, io));
    int[] a = new int[72];
    Arrays.fill(a, 0xffdd1111);
    assert matcher.visuallySimilar("red", a, 1) == null;
    assert matcher.visuallySimilar("portrait", a, .5f) == null;
    Arrays.fill(a, 0xffdd1010);
    assert "red".equals(matcher.visuallySimilar("similar", a, 1));
    Arrays.fill(a, 0xff0000ff);
    assert matcher.visuallySimilar("different", a, 1) == null;
    System.out.println(
        "Photo matcher passed on the JVM, including 50,000 unique sizes without reading file"
            + " contents.");
  }
}
