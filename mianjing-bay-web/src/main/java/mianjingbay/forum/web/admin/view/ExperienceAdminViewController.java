package mianjingbay.forum.web.admin.view;

import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@Permission(role = UserRole.ADMIN)
@RequestMapping(path = "/admin-view/experience")
public class ExperienceAdminViewController {
    @GetMapping(path = {"", "/"})
    public String index() {
        return "views/experience/admin";
    }
}
