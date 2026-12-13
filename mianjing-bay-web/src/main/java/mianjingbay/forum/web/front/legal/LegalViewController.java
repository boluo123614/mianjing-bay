package mianjingbay.forum.web.front.legal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LegalViewController {
    @GetMapping("/legal/terms")
    public String terms() {
        return "views/legal/terms";
    }

    @GetMapping("/legal/privacy")
    public String privacy() {
        return "views/legal/privacy";
    }
}
