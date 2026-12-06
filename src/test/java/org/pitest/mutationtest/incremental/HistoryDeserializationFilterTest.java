package org.pitest.mutationtest.incremental;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.pitest.classinfo.ClassHash;
import org.pitest.classinfo.ClassIdentifier;
import org.pitest.classinfo.ClassName;
import org.pitest.classinfo.HierarchicalClassId;
import org.pitest.classpath.CodeSource;
import org.pitest.coverage.CoverageDatabase;
import org.pitest.mutationtest.ClassHistory;
import org.pitest.mutationtest.DetectionStatus;
import org.pitest.mutationtest.MutationResult;
import org.pitest.mutationtest.MutationStatusTestPair;
import org.pitest.mutationtest.engine.MutationIdentifier;
import org.pitest.mutationtest.report.MutationTestResultMother;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class HistoryDeserializationFilterTest {

  private static final String COV = BigInteger.TEN.toString(16);

  private final Writer output = new StringWriter();

  private final WriterFactory writerFactory = new WriterFactory() {
    @Override
    public PrintWriter create() {
      return new PrintWriter(HistoryDeserializationFilterTest.this.output);
    }

    @Override
    public void close() {

    }
  };

  @Mock
  private CoverageDatabase coverage;

  @Mock
  private CodeSource code;

  @Before
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    when(this.coverage.getCoverageIdForClass(any(ClassName.class)))
        .thenReturn(BigInteger.TEN);
  }

  @Test
  public void rejectsHostileResultPayload() throws IOException {
    final String history = "0\n" + serialize(new File("hostile-result")) + "\n";

    final ObjectOutputStreamHistory testee = historyFor(history);
    testee.initialize();

    assertTrue(testee.getHistoricResults().isEmpty());
  }

  @Test
  public void rejectsHostileClassPathPayload() throws IOException {
    final String history = "1\n" + serialize(new File("hostile-classpath")) + "\n";

    final ObjectOutputStreamHistory testee = historyFor(history);
    testee.initialize();

    assertTrue(testee.getHistoricClassPath().isEmpty());
  }

  @Test
  public void allowsLegitimateHistoryToRoundTrip() throws IOException {
    final HierarchicalClassId foo = new HierarchicalClassId(
        new ClassIdentifier(0, ClassName.fromString("foo")), "");
    final ClassHistory classHistory = new ClassHistory(foo, COV);

    final ClassHash classHash = mock(ClassHash.class);
    when(classHash.getHierarchicalId()).thenReturn(foo);
    when(this.code.getAllClassAndTestNames())
        .thenReturn(Collections.singleton(foo.getName()));
    when(this.code.fetchClassHashes(any()))
        .thenReturn(Collections.singletonList(classHash));

    final ObjectOutputStreamHistory writer = new ObjectOutputStreamHistory(
        this.code, this.writerFactory, Optional.<Reader> empty());
    writer.processCoverage(this.coverage);

    final MutationResult result = new MutationResult(
        MutationTestResultMother.createDetails("foo"),
        new MutationStatusTestPair(1, DetectionStatus.KILLED, "testName"));
    writer.recordResult(result);

    final ObjectOutputStreamHistory reader = historyFor(this.output.toString());
    reader.initialize();

    final Map<ClassName, ClassHistory> expectedClassPath = new HashMap<>();
    expectedClassPath.put(classHistory.getName(), classHistory);
    assertEquals(expectedClassPath, reader.getHistoricClassPath());

    final Map<MutationIdentifier, MutationStatusTestPair> expectedResults = new HashMap<>();
    expectedResults.put(result.getDetails().getId(),
        result.getStatusTestPair());
    assertEquals(expectedResults, reader.getHistoricResults());
  }

  @Test
  public void appliesFilterWhenReadingClassPath() throws IOException {
    final HierarchicalClassId foo = new HierarchicalClassId(
        new ClassIdentifier(0, ClassName.fromString("foo")), "");
    final String history = "1\n"
        + serialize(new HostileClassHistory(foo, COV)) + "\n";

    final ObjectOutputStreamHistory testee = historyFor(history);
    testee.initialize();

    assertTrue(testee.getHistoricClassPath().isEmpty());
  }

  @Test
  public void rejectsFileClass() {
    assertEquals(ObjectInputFilter.Status.REJECTED, check(File.class));
  }

  @Test
  public void rejectsJndiClass() {
    assertEquals(ObjectInputFilter.Status.REJECTED,
        check(javax.naming.InitialContext.class));
  }

  @Test
  public void allowsPitestValueClass() {
    assertEquals(ObjectInputFilter.Status.ALLOWED, check(ClassHistory.class));
  }

  @Test
  public void allowsString() {
    assertEquals(ObjectInputFilter.Status.ALLOWED, check(String.class));
  }

  @Test
  public void allowsArrayList() {
    assertEquals(ObjectInputFilter.Status.ALLOWED, check(ArrayList.class));
  }

  @Test
  public void rejectsArrayOfDisallowedComponent() {
    assertEquals(ObjectInputFilter.Status.REJECTED, check(File[].class));
  }

  @Test
  public void allowsArrayOfAllowedComponent() {
    assertEquals(ObjectInputFilter.Status.ALLOWED, check(String[].class));
  }

  @Test
  public void returnsUndecidedForNullSerialClass() {
    assertEquals(ObjectInputFilter.Status.UNDECIDED, check(filterInfo(null)));
  }

  @Test
  public void rejectsGraphDeeperThanLimit() {
    final ObjectInputFilter.FilterInfo info = filterInfo(String.class);
    when(info.depth()).thenReturn(ObjectOutputStreamHistory.MAX_DEPTH + 1);

    assertEquals(ObjectInputFilter.Status.REJECTED, check(info));
  }

  @Test
  public void rejectsGraphWithTooManyReferences() {
    final ObjectInputFilter.FilterInfo info = filterInfo(String.class);
    when(info.references())
        .thenReturn(ObjectOutputStreamHistory.MAX_REFERENCES + 1);

    assertEquals(ObjectInputFilter.Status.REJECTED, check(info));
  }

  private static ObjectInputFilter.Status check(Class<?> serialClass) {
    return check(filterInfo(serialClass));
  }

  private static ObjectInputFilter.Status check(
      ObjectInputFilter.FilterInfo info) {
    return ObjectOutputStreamHistory.HISTORY_FILE_FILTER.checkInput(info);
  }

  private static ObjectInputFilter.FilterInfo filterInfo(Class<?> serialClass) {
    final ObjectInputFilter.FilterInfo info = mock(
        ObjectInputFilter.FilterInfo.class);
    when(info.depth()).thenReturn(1L);
    when(info.references()).thenReturn(1L);
    when(info.arrayLength()).thenReturn(-1L);
    doReturn(serialClass).when(info).serialClass();
    return info;
  }

  private ObjectOutputStreamHistory historyFor(String history) {
    return new ObjectOutputStreamHistory(this.code, this.writerFactory,
        Optional.of(new StringReader(history)));
  }

  private static String serialize(Object value) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(value);
    }
    return Base64.getEncoder().encodeToString(bytes.toByteArray());
  }

  /**
   * Allowed by package name, but carries a field of a disallowed type. Without
   * the filter installed this would deserialize successfully and populate the
   * historic classpath, so this proves the filter is actually applied.
   */
  private static final class HostileClassHistory extends ClassHistory {
    private static final long serialVersionUID = 1L;
    private final File payload = new File("hostile-nested");

    HostileClassHistory(HierarchicalClassId id, String coverageId) {
      super(id, coverageId);
    }
  }

}
