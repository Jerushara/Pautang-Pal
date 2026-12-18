package utangpal;

import java.sql.*;

public class Db {
    public static Connection get() throws SQLException {
        return DriverManager.getConnection(Config.get("db.url"), Config.get("db.user"), Config.get("db.pass"));
    }
}
