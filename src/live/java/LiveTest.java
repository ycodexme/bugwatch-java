import com.roomylabs.bugwatch.Bugwatch;

public class LiveTest {
    public static void main(String[] args) {
        Bugwatch.init("https://fc52164cd6faf5f7244edf4b7f6ac910@bugwatch-api.querymindx.tech/api/1", "production", "1.0.0", false, false, false);
        try {
            throw new ArithmeticException("Java SDK live test");
        } catch (Exception e) {
            String id1 = Bugwatch.captureException(e);
            System.out.println("sent: " + id1);
        }
        String id2 = Bugwatch.captureMessage("Java SDK live message", "info", null);
        System.out.println("sent: " + id2);
        Bugwatch.flush();
    }
}
