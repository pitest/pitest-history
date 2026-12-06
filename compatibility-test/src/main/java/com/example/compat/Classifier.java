package com.example.compat;

/** Small helper with a chain of conditionals for pitest to mutate. */
public class Classifier {

  public String describe(int value) {
    if (value < 0) {
      return "negative";
    }
    if (value == 0) {
      return "zero";
    }
    return "positive";
  }
}
