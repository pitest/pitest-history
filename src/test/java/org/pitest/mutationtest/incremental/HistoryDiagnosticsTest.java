package org.pitest.mutationtest.incremental;

import org.junit.After;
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
import org.pitest.mutationtest.DetectionStatus;
import org.pitest.mutationtest.MutationResult;
import org.pitest.mutationtest.MutationStatusTestPair;
import org.pitest.mutationtest.report.MutationTestResultMother;
import org.pitest.util.Log;

import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.stream.Collectors;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HistoryDiagnosticsTest {

  private static final String WRITTEN_ONE  = "History written 1 mutation results for 1 classes";
  private static final String RESTORED_ONE = "History restored 1 mutation results for 1 classes";

  private final Writer        output        = new StringWriter();

  private final WriterFactory writerFactory = new WriterFactory() {

    @Override
    public PrintWriter create() {
      return new PrintWriter(HistoryDiagnosticsTest.this.output);
    }

    @Override
    public void close() {

    }

  };

  private ObjectOutputStreamHistory testee;
  private LogCatcher                logCatcher;

  @Mock
  private CoverageDatabase coverage;

  @Mock
  private CodeSource       code;

  @Before
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    when(this.coverage.getCoverageIdForClass(any(ClassName.class)))
        .thenReturn(BigInteger.TEN);

    this.logCatcher = new LogCatcher();
    Log.getLogger().addHandler(this.logCatcher);
    Log.getLogger().setLevel(Level.ALL);
  }

  @After
  public void tearDown() {
    Log.getLogger().removeHandler(this.logCatcher);
  }

  @Test
  public void logsNumberOfResultsAndClassesWritten() {
    recordOneClassAndOneResult();

    assertTrue(this.logCatcher.logEntries.contains(WRITTEN_ONE));
  }

  @Test
  public void logsNumberOfResultsAndClassesRestored() {
    recordOneClassAndOneResult();

    this.testee = new ObjectOutputStreamHistory(this.code, this.writerFactory,
        Optional.<Reader>of(new StringReader(this.output.toString())));
    this.testee.initialize();

    assertTrue(this.logCatcher.logEntries.contains(RESTORED_ONE));
  }

  @Test
  public void doesNotLogRestoredCountsWhenHistoryDisabled() {
    this.testee = new ObjectOutputStreamHistory(this.code, this.writerFactory,
        Optional.<Reader> empty());

    this.testee.initialize();

    assertFalse(this.logCatcher.logEntries.stream()
        .anyMatch(entry -> entry.startsWith("History restored")));
  }

  @Test
  public void closesWriterFactory() {
    final WriterFactory factory = mock(WriterFactory.class);
    when(factory.create()).thenReturn(new PrintWriter(new StringWriter()));

    this.testee = new ObjectOutputStreamHistory(this.code, factory,
        Optional.<Reader> empty());
    this.testee.close();

    verify(factory).close();
  }

  private void recordOneClassAndOneResult() {
    final HierarchicalClassId foo = new HierarchicalClassId(
        new ClassIdentifier(0, ClassName.fromString("foo")), "");
    recordClassPathWithTestee(foo);

    final MutationResult result = new MutationResult(
        MutationTestResultMother.createDetails("foo"),
        new MutationStatusTestPair(1, DetectionStatus.KILLED, "testName"));

    this.testee.recordResult(result);
    this.testee.close();
  }

  private void recordClassPathWithTestee(
      final HierarchicalClassId... classIdentifiers) {
    this.testee = new ObjectOutputStreamHistory(this.code, this.writerFactory,
        Optional.<Reader> empty());
    final Collection<ClassHash> ids = Arrays.asList(classIdentifiers).stream()
        .map(id -> new ClassHash() {
          @Override
          public ClassIdentifier getId() {
            return id.getId();
          }

          @Override
          public ClassName getName() {
            return id.getName();
          }

          @Override
          public BigInteger getDeepHash() {
            return BigInteger.ZERO;
          }

          @Override
          public HierarchicalClassId getHierarchicalId() {
            return id;
          }
        }).collect(Collectors.toList());

    when(this.code.fetchClassHashes(any(Collection.class))).thenReturn(ids);
    this.testee.processCoverage(this.coverage);
  }

  private static class LogCatcher extends Handler {

    final ArrayList<String> logEntries = new ArrayList<>();

    @Override
    public void publish(final LogRecord record) {
      this.logEntries.add(record.getMessage());
    }

    @Override
    public void flush() { }

    @Override
    public void close() throws SecurityException { }
  }
}
