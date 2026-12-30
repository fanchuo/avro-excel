package org.fanchuo.avroexcel.core.avroutil;

import java.util.concurrent.CompletableFuture;
import org.apache.avro.generic.GenericRecord;

@FunctionalInterface
public interface ValidationHandler {
  CompletableFuture<ErrorMessage> validate(Object address, GenericRecord genericRecord);
}
