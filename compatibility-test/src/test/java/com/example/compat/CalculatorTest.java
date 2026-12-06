package com.example.compat;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CalculatorTest {

  private final Calculator calculator = new Calculator();

  @Test
  public void addsNumbers() {
    assertEquals(5, calculator.add(2, 3));
    assertEquals(0, calculator.add(-1, 1));
  }

  @Test
  public void clampsValuesOutsideTheRange() {
    assertEquals(0, calculator.clamp(-5, 0, 10));
    assertEquals(10, calculator.clamp(15, 0, 10));
    assertEquals(5, calculator.clamp(5, 0, 10));
  }
}
