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

public final class Conversion implements ValidationHandler, Consumer<ErrorMessage> {
  private ValidationHandler validationHandler = this;
  private Consumer<ErrorMessage> errorHandler = this;
  private int bufferCapacity = 5;

  @Override
  public ErrorMessage validate(Object address, GenericRecord genericRecord) {
    return null;
  }

  @Override
  public void accept(ErrorMessage errorMessage) {
    System.err.println(errorMessage.toString());
  }

  public Conversion onErrors(Consumer<ErrorMessage> errorHandler) {
    this.errorHandler = errorHandler;
    return this;
  }

  public Conversion withCustomCheck(ValidationHandler validationHandler) {
    this.validationHandler = validationHandler;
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
      throws IOException {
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
      throws IOException {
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
      throws IOException {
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
      throws IOException {
    try (GenericRecordIterator recordIterator = decoderBuilder.build(inputFile);
        GenericRecordConsumer recordConsumer =
            encoderBuilder.build(recordIterator.getSchema(), outputFile)) {
      convert(recordIterator, recordConsumer);
    }
  }

  private static class Msg {
    public Msg(Future<ValidatedGenericRecord> future) {
      this.future = future;
    }

    final Future<ValidatedGenericRecord> future;
  }

  private void convert(GenericRecordIterator recordIterator, GenericRecordConsumer recordConsumer)
      throws IOException {
    final BlockingQueue<Msg> queue = new ArrayBlockingQueue<>(this.bufferCapacity);
    ExecutorService executorService = Executors.newWorkStealingPool();
    try {
      executorService.execute(
          () -> {
            try {
              ValidatedGenericRecord record;
              try {
                while ((record = recordIterator.readRecord()) != null) {
                  final ValidatedGenericRecord r = record;
                  queue.put(
                      new Msg(
                          executorService.submit(
                              () -> {
                                if (r.isValid()) {
                                  ErrorMessage msg =
                                      validationHandler.validate(
                                          r.getAddress(), r.getGenericRecord());
                                  if (msg != null) {
                                    return new ValidatedGenericRecord(r.getAddress(), msg);
                                  }
                                }
                                return r;
                              })));
                }
              } catch (IOException e) {
                queue.put(new Msg(CompletableFuture.failedFuture(e)));
              }
              queue.put(new Msg(null));
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          });

      Msg msg;
      while (true) {
        try {
          msg = queue.take();
          if (msg.future == null) return;
          ValidatedGenericRecord record = msg.future.get();
          if (record.isValid()) {
            final GenericRecord r = record.getGenericRecord();
            recordConsumer.writeRecord(r);
          } else {
            errorHandler.accept(record.getErrorMessage());
          }
        } catch (InterruptedException e) {
          throw new IOException(e);
        } catch (ExecutionException e) {
          Throwable cause = e.getCause();
          if (cause instanceof IOException) throw (IOException) cause;
          else throw new IOException(cause);
        }
      }
    } finally {
      executorService.shutdown();
      try {
        while (true) {
          if (executorService.awaitTermination(1L, TimeUnit.DAYS)) break;
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
