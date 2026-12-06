package com.example.compat;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClassifierTest {

  private final Classifier classifier = new Classifier();

  @Test
  public void describesNegativeAndZero() {
    assertEquals("negative", classifier.describe(-1));
    assertEquals("zero", classifier.describe(0));
  }

  @Test
  public void describesPositive() {
    assertEquals("positive", classifier.describe(1));
  }
}
