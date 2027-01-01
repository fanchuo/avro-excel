package org.fanchuo.avroexcel.core.avroutil;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.apache.avro.generic.GenericRecord;
import org.fanchuo.avroexcel.core.decoder.GenericRecordIterator;
import org.fanchuo.avroexcel.core.decoder.IDecoderBuilder;
import org.fanchuo.avroexcel.core.decoder.ValidatedGenericRecord;
import org.fanchuo.avroexcel.core.encoder.GenericRecordConsumer;
import org.fanchuo.avroexcel.core.encoder.IEncoderBuilder;

public final class Conversion implements ValidationHandler, Consumer<ErrorMessage>, ThreadFactory {
  private ValidationHandler validationHandler = this;
  private Consumer<ErrorMessage> errorHandler = this;
  private ThreadFactory threadFactory = this;
  private int bufferCapacity = 100;

  @Override
  public CompletableFuture<ErrorMessage> validate(Object address, GenericRecord genericRecord) {
    return CompletableFuture.completedFuture(null);
  }

  @Override
  public void accept(ErrorMessage errorMessage) {
    System.err.println(errorMessage.toString());
  }

  public Conversion onErrors(Consumer<ErrorMessage> errorHandler) {
    this.errorHandler = errorHandler;
    return this;
  }

  @Override
  public Thread newThread(Runnable r) {
    return new Thread(r);
  }

  public Conversion withCustomCheck(ValidationHandler validationHandler) {
    this.validationHandler = validationHandler;
    return this;
  }

  public Conversion withThreadFactory(ThreadFactory threadFactory) {
    this.threadFactory = threadFactory;
    return this;
  }

  public Conversion withBufferCapacity(int bufferCapacity) {
    this.bufferCapacity = bufferCapacity;
    return this;
  }

  public void convert(
      InputStream inputStream,
      OutputStream outputStream,
      IDecoderBuilder decoderBuilder,
      IEncoderBuilder encoderBuilder)
      throws IOException, InterruptedException {
    try (GenericRecordIterator recordIterator = decoderBuilder.build(inputStream);
        GenericRecordConsumer recordConsumer =
            encoderBuilder.build(recordIterator.getSchema(), outputStream)) {
      convert(recordIterator, recordConsumer);
    }
  }

  public void convert(
      InputStream inputStream,
      Path outputFile,
      IDecoderBuilder decoderBuilder,
      IEncoderBuilder encoderBuilder)
      throws IOException, InterruptedException {
    try (GenericRecordIterator recordIterator = decoderBuilder.build(inputStream);
        GenericRecordConsumer recordConsumer =
            encoderBuilder.build(recordIterator.getSchema(), outputFile)) {
      convert(recordIterator, recordConsumer);
    }
  }

  public void convert(
      Path inputFile,
      OutputStream outputStream,
      IDecoderBuilder decoderBuilder,
      IEncoderBuilder encoderBuilder)
      throws IOException, InterruptedException {
    try (GenericRecordIterator recordIterator = decoderBuilder.build(inputFile);
        GenericRecordConsumer recordConsumer =
            encoderBuilder.build(recordIterator.getSchema(), outputStream)) {
      convert(recordIterator, recordConsumer);
    }
  }

  public void convert(
      Path inputFile,
      Path outputFile,
      IDecoderBuilder decoderBuilder,
      IEncoderBuilder encoderBuilder)
      throws IOException, InterruptedException {
    try (GenericRecordIterator recordIterator = decoderBuilder.build(inputFile);
        GenericRecordConsumer recordConsumer =
            encoderBuilder.build(recordIterator.getSchema(), outputFile)) {
      convert(recordIterator, recordConsumer);
    }
  }

  private void convert(GenericRecordIterator recordIterator, GenericRecordConsumer recordConsumer)
      throws IOException, InterruptedException {
    final ObjectBuffer<CompletableFuture<ValidatedGenericRecord>> queue =
        new ObjectBuffer<>(this.bufferCapacity);
    Thread t =
        this.threadFactory.newThread(
            () -> {
              try {
                ValidatedGenericRecord record;
                try {
                  while ((record = recordIterator.readRecord()) != null) {
                    final ValidatedGenericRecord r = record;
                    final CompletableFuture<ValidatedGenericRecord> outFuture;
                    if (r.isValid()) {
                      CompletableFuture<ErrorMessage> future =
                          validationHandler.validate(r.getAddress(), r.getGenericRecord());
                      outFuture =
                          future.thenApply(
                              msg -> {
                                if (msg != null) {
                                  return new ValidatedGenericRecord(r.getAddress(), msg);
                                }
                                return r;
                              });
                    } else {
                      outFuture = CompletableFuture.completedFuture(r);
                    }
                    queue.put(outFuture);
                  }
                } catch (IOException e) {
                  try {
                    queue.put(CompletableFuture.failedFuture(e));
                  } catch (IOException ex) {
                    // Queue was closed, not supposed to happen
                  }
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              } finally {
                queue.shutdown();
              }
            });
    t.start();
    try {
      while (true) {
        try {
          CompletableFuture<ValidatedGenericRecord> msg = queue.take();
          if (msg == null) return;
          ValidatedGenericRecord record = msg.get();
          if (record.isValid()) {
            final GenericRecord r = record.getGenericRecord();
            recordConsumer.writeRecord(r);
          } else {
            errorHandler.accept(record.getErrorMessage());
          }
        } catch (ExecutionException e) {
          Throwable cause = e.getCause();
          if (cause instanceof IOException) throw (IOException) cause;
          else throw new IOException(cause);
        }
      }
    } finally {
      t.join();
    }
  }
}
