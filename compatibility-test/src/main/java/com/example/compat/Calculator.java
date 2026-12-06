package com.example.compat;

/** Small arithmetic helper with a couple of branches for pitest to mutate. */
public class Calculator {

  public int add(int a, int b) {
    return a + b;
  }

  public int clamp(int value, int min, int max) {
    if (value < min) {
      return min;
    }
    if (value > max) {
      return max;
    }
    return value;
  }
}
