package mianjingbay.forum.web.hook.filter;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.util.UrlPathHelper;

import javax.servlet.http.HttpServletRequest;

/** 密码注册和知识星球人工绑定共用此入口。 */
public final class RegistrationRequest {
    public static final String PATH = "/login/register";

    private RegistrationRequest() {
    }

    public static boolean matches(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return PATH.equals(StringUtils.stripEnd(path, "/"));
    }
}
