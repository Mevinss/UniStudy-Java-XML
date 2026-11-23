package kz.unistudy;

import java.nio.file.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

@SpringBootApplication
public class Application {
  public static void main(String[] args) {
    SpringApplication.run(Application.class, args);
  }

  @Bean
  Path storage(Environment env) throws Exception {
    return Files.createDirectories(
        Path.of(env.getProperty("UNISTUDY_STORAGE", "storage/files")).toAbsolutePath().normalize());
  }

  @Bean
  DataSource dataSource(Environment env) throws Exception {
    Path path = Path.of(env.getProperty("UNISTUDY_DB", "private/unistudy.db")).toAbsolutePath();
    Files.createDirectories(path.getParent());
    SQLiteConfig config = new SQLiteConfig();
    config.enforceForeignKeys(true);
    config.setBusyTimeout(15000);
    config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
    var source = new SQLiteDataSource(config);
    source.setUrl("jdbc:sqlite:" + path);
    new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
    try (var c = source.getConnection();
        var st = c.createStatement()) {
      c.setAutoCommit(false);
      boolean found = false;
      try (var rs = st.executeQuery("PRAGMA table_info(subjects)")) {
        while (rs.next()) if ("external_links".equals(rs.getString("name"))) found = true;
      }
      if (!found)
        st.executeUpdate(
            "ALTER TABLE subjects ADD COLUMN external_links TEXT NOT NULL DEFAULT '[]'");
      st.executeUpdate("UPDATE users SET must_change_password=0 WHERE must_change_password<>0");
      c.commit();
    }
    return source;
  }
}
