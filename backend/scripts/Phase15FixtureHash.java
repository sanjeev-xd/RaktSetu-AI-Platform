import java.io.BufferedReader;
import java.io.InputStreamReader;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class Phase15FixtureHash {
    public static void main(String[] args) throws Exception {
        var input = new BufferedReader(new InputStreamReader(System.in));
        System.out.println(new BCryptPasswordEncoder().encode(input.readLine()));
    }
}
