package com.fa26se088.filmlink.controller.order;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.concurrent.Callable;
import org.slf4j.LoggerFactory;

/** Đếm câu SQL của Hibernate và của {@code JdbcTemplate} chạy trong một request MockMvc. */
public final class SqlStatementCounter {

  private SqlStatementCounter() {}

  public static long count(Callable<?> request) throws Exception {
    ListAppender<ILoggingEvent> events = new ListAppender<>();
    events.start();
    List<Logger> loggers =
        List.of(
            (Logger) LoggerFactory.getLogger("org.hibernate.SQL"),
            (Logger) LoggerFactory.getLogger("org.springframework.jdbc.core.JdbcTemplate"));
    List<Level> levels = loggers.stream().map(logger -> logger.getEffectiveLevel()).toList();
    List<Boolean> additive = loggers.stream().map(Logger::isAdditive).toList();
    for (Logger logger : loggers) {
      logger.setLevel(Level.DEBUG);
      logger.setAdditive(false);
      logger.addAppender(events);
    }
    try {
      request.call();
    } finally {
      for (int i = 0; i < loggers.size(); i++) {
        loggers.get(i).detachAppender(events);
        loggers.get(i).setAdditive(additive.get(i));
        loggers.get(i).setLevel(levels.get(i));
      }
    }
    // JdbcTemplate ghi hai dòng cho một câu query; chỉ dòng có nội dung SQL được đếm.
    return events.list.stream()
        .filter(
            event ->
                event.getLoggerName().equals("org.hibernate.SQL")
                    || event.getFormattedMessage().matches("(?s)Executing[^\\[]*SQL.*\\[.*"))
        .count();
  }
}
