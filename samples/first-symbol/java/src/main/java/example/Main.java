package example;

import java.io.IOException;

public class Main {
    public static void main(String[] args) throws IOException {
        try (var input = Main.class.getResourceAsStream("/System.map")) {
            if (input == null) throw new IOException("Missing System.map");
            var source = FirstSymbol.snapshot(input.readAllBytes());
            System.out.println(FirstSymbol.lookup(source, "example_start"));
        }
    }
}
