package org.pitest.mutationtest.incremental;

import org.pitest.classinfo.ClassHash;
import org.pitest.classinfo.ClassName;
import org.pitest.classinfo.HierarchicalClassId;
import org.pitest.classpath.CodeSource;
import org.pitest.coverage.CoverageDatabase;
import org.pitest.mutationtest.*;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.MutationIdentifier;
import org.pitest.util.Log;
import org.pitest.util.Unchecked;

import java.io.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public class ObjectOutputStreamHistory implements History {

  private static final Logger                                   LOG               = Log
      .getLogger();

  /**
   * Bounds on the object graph accepted from a history file. History files are
   * an untrusted input (they are commonly shared through CI caches), so they
   * must not be able to exhaust the build's memory or stack. These are sanity
   * bounds on a malformed graph, not tuning knobs: the allowlist is the
   * security control, and a legitimate history accumulates results across runs
   * (roughly 15-20 references per result), so the reference bound is
   * intentionally high.
   */
  static final long MAX_DEPTH        = 100L;
  static final long MAX_REFERENCES   = 10_000_000L;
  private static final long MAX_ARRAY_LENGTH = 1_000_000L;

  private static final Set<String> ALLOWED_JAVA_LANG_CLASSES = Set.of(
      "java.lang.String",
      "java.lang.Boolean",
      "java.lang.Byte",
      "java.lang.Short",
      "java.lang.Integer",
      "java.lang.Long",
      "java.lang.Float",
      "java.lang.Double",
      "java.lang.Character",
      // Superclasses reported to the filter for boxed primitives and enums.
      "java.lang.Number",
      "java.lang.Enum");

  private static final Set<String> ALLOWED_JAVA_UTIL_CLASSES = Set.of(
      "java.util.ArrayList",
      "java.util.LinkedList",
      "java.util.Vector",
      "java.util.ArrayDeque",
      "java.util.PriorityQueue",
      "java.util.HashMap",
      "java.util.LinkedHashMap",
      "java.util.TreeMap",
      "java.util.Hashtable",
      "java.util.EnumMap",
      "java.util.HashSet",
      "java.util.LinkedHashSet",
      "java.util.TreeSet",
      "java.util.EnumSet");

  /**
   * Allowlist for objects read from the history file. Only the value types
   * written by this plugin, JDK value types, and collection implementations are
   * accepted; everything else is rejected before it can be instantiated.
   */
  static final ObjectInputFilter HISTORY_FILE_FILTER = info -> {
    if ((info.depth() > MAX_DEPTH) || (info.references() > MAX_REFERENCES)
        || (info.arrayLength() > MAX_ARRAY_LENGTH)) {
      return ObjectInputFilter.Status.REJECTED;
    }

    Class<?> clazz = info.serialClass();
    if (clazz == null) {
      // Not a class (e.g. a back-reference or a primitive value).
      return ObjectInputFilter.Status.UNDECIDED;
    }

    while (clazz.isArray()) {
      clazz = clazz.getComponentType();
    }

    if (clazz == Object.class) {
      // Component type of a reference array; its elements are checked
      // individually as they are deserialized.
      return ObjectInputFilter.Status.ALLOWED;
    }

    return isAllowed(clazz) ? ObjectInputFilter.Status.ALLOWED
        : ObjectInputFilter.Status.REJECTED;
  };

  private static boolean isAllowed(Class<?> clazz) {
    if (clazz.isPrimitive()) {
      return true;
    }

    final String name = clazz.getName();
    if (name.startsWith("org.pitest.")) {
      return true;
    }
    if (ALLOWED_JAVA_LANG_CLASSES.contains(name)
        || ALLOWED_JAVA_UTIL_CLASSES.contains(name)) {
      return true;
    }
    return name.startsWith("java.util.Collections$")
        || name.startsWith("java.util.Arrays$")
        || name.startsWith("java.util.ImmutableCollections$");
  }

  private final CodeSource code;
  private final WriterFactory                                   outputFactory;
  private final BufferedReader                                  input;
  private final Map<MutationIdentifier, MutationStatusTestPair> previousResults   = new HashMap<>();
  private final Map<ClassName, ClassHistory>                    previousClassPath = new HashMap<>();
  private CoverageDatabase coverageData;

  public ObjectOutputStreamHistory(CodeSource code, WriterFactory output,
                                   final Optional<Reader> input) {
    this.code = code;
    this.outputFactory = output;
    this.input = createReader(input);
  }

  private BufferedReader createReader(Optional<Reader> input) {
    return input.map(BufferedReader::new)
            .orElse(null);
  }

  @Override
  public void recordResult(final MutationResult result) {
    final PrintWriter output = this.outputFactory.create();
    output.println(serialize(new IdResult(
        result.getDetails().getId(), result.getStatusTestPair())));
    output.flush();
  }

  @Override
  public List<MutationResult> analyse(List<MutationDetails> mutationsForClasses) {
     final MutationAnalyser analyser =  new IncrementalAnalyser(new CodeHistory(code, this.previousResults, this.previousClassPath),
            this.coverageData);
    return analyser.analyse(mutationsForClasses);
  }

  @Override
  public void close() {

  }

  @Override
  public void initialize() {
    if (this.input != null) {
      restoreClassPath();
      restoreResults();
      try {
        this.input.close();
      } catch (final IOException e) {
        throw Unchecked.translateCheckedException(e);
      }
    }
  }

  @Override
  public void processCoverage(CoverageDatabase coverageData) {
    this.coverageData = coverageData;
    recordClassPath(coverageData);
  }

  private void recordClassPath(CoverageDatabase coverageData) {
    Set<ClassName> allClassNames = code.getAllClassAndTestNames();

    // sort by classname to ensure order consistent across machines
    List<HierarchicalClassId> ids = this.code.fetchClassHashes(allClassNames).stream()
            .map(ClassHash::getHierarchicalId)
            .sorted(Comparator.comparing(HierarchicalClassId::getName))
            .collect(Collectors.toList());

    final PrintWriter output = this.outputFactory.create();
    output.println(ids.size());
    for (final HierarchicalClassId each : ids) {
      final ClassHistory coverage = new ClassHistory(each,
              coverageData.getCoverageIdForClass(each.getName()).toString(16));
      output.println(serialize(coverage));
    }
    output.flush();
  }


  private void restoreResults() {
    String line;
    try {
      line = this.input.readLine();
      while (line != null) {
        final IdResult result = deserialize(line, IdResult.class);
        this.previousResults.put(result.id, result.status);
        line = this.input.readLine();
      }
    } catch (final Exception e) {
      LOG.warning("Could not read previous results");
    }
  }

  private void restoreClassPath() {
    try {
      final long classPathSize = Long.parseLong(this.input.readLine());
      for (int i = 0; i != classPathSize; i++) {
        final ClassHistory coverage = deserialize(this.input.readLine(),
            ClassHistory.class);
        this.previousClassPath.put(coverage.getName(), coverage);
      }
    } catch (final IOException e) {
      LOG.warning("Could not read previous classpath");
    }
  }

  private <T> T deserialize(String string, Class<T> clazz) throws IOException {
    try {
      final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(
          Base64.getDecoder().decode(string));
      final ObjectInputStream objectInputStream = new ObjectInputStream(
          byteArrayInputStream);
      objectInputStream.setObjectInputFilter(HISTORY_FILE_FILTER);
      return clazz.cast(objectInputStream.readObject());
    } catch (final ClassNotFoundException e) {
      throw Unchecked.translateCheckedException(e);
    }
  }

  private <T> String serialize(T t) {
    try {
      final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
      final ObjectOutputStream objectOutputStream = new ObjectOutputStream(
          byteArrayOutputStream);
      objectOutputStream.writeObject(t);
      return Base64.getEncoder().encodeToString(byteArrayOutputStream.toByteArray());
    } catch (final IOException e) {
      throw Unchecked.translateCheckedException(e);
    }
  }

  public Map<ClassName, ClassHistory> getHistoricClassPath() {
    return this.previousClassPath;
  }

  public Map<MutationIdentifier, MutationStatusTestPair> getHistoricResults() {
    return this.previousResults;
  }

  private static class IdResult implements Serializable {
    private static final long    serialVersionUID = 1L;
    final MutationIdentifier     id;
    final MutationStatusTestPair status;

    IdResult(final MutationIdentifier id, final MutationStatusTestPair status) {
      this.id = id;
      this.status = status;
    }

  }

}