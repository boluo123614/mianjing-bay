package mianjingbay.forum.web.admin.rest;

import mianjingbay.forum.api.model.vo.ResVo;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuDetailDTO;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPreviewAiReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPreviewAiResDTO;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPreviewMatchReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPreviewMatchResDTO;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPublishReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPublishResDTO;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuSaveReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuValidateReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuValidateResDTO;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.service.config.service.WxMenuService;
import io.swagger.annotations.Api;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/**
 * 微信菜单后台控制器
 *
 * @author Codex
 * @date 2026/3/23
 */
@RestController
@Permission(role = UserRole.LOGIN)
@Api(value = "微信菜单后台控制器", tags = "微信菜单")
@RequestMapping(path = {"api/admin/wx/menu/", "admin/wx/menu/"})
public class WxMenuAdminController {
    @Resource
    private WxMenuService wxMenuService;

    @Permission(role = UserRole.ADMIN)
    @GetMapping(path = "detail")
    public ResVo<WxMenuDetailDTO> detail() {
        return ResVo.ok(wxMenuService.getDetail());
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "save")
    public ResVo<String> save(@RequestBody WxMenuSaveReq req) {
        wxMenuService.saveDraft(req);
        return ResVo.ok();
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "validate")
    public ResVo<WxMenuValidateResDTO> validate(@RequestBody(required = false) WxMenuValidateReq req) {
        return ResVo.ok(wxMenuService.validate(req));
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "publish")
    public ResVo<WxMenuPublishResDTO> publish(@RequestBody(required = false) WxMenuPublishReq req) {
        return ResVo.ok(wxMenuService.publish(req));
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "sync")
    public ResVo<WxMenuDetailDTO> sync() {
        return ResVo.ok(wxMenuService.syncRemoteToDraft());
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "preview/match")
    public ResVo<WxMenuPreviewMatchResDTO> previewMatch(@RequestBody(required = false) WxMenuPreviewMatchReq req) {
        return ResVo.ok(wxMenuService.previewMatch(req));
    }

    @Permission(role = UserRole.ADMIN)
    @PostMapping(path = "preview/ai")
    public ResVo<WxMenuPreviewAiResDTO> previewAi(@RequestBody(required = false) WxMenuPreviewAiReq req) {
        return ResVo.ok(wxMenuService.previewAi(req));
    }
}
