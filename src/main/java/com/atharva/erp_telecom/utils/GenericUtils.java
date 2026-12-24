package com.atharva.erp_telecom.utils;


import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

public class GenericUtils {
    // Method to filter and return certain items from a List<Items>
    public static <T> List<T> filterRows(
            List<T> source,
            Predicate<T> condition
    ) {
        return source.stream()
                .filter(condition)
                .toList();
    }

    public static <T> BigDecimal sum(
            List<T> source,
            Function<T, BigDecimal> extractor
    ) {
        return source.stream()
                .map(extractor)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }


}
