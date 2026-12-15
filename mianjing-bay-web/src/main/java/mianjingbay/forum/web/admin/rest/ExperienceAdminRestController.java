package mianjingbay.forum.web.admin.rest;

import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.ResVo;
import mianjingbay.forum.api.model.vo.experience.CompanyDTO;
import mianjingbay.forum.api.model.vo.experience.CompanySaveReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceAdminSearchReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceReviewReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceVersionReq;
import mianjingbay.forum.api.model.vo.experience.JobPositionDTO;
import mianjingbay.forum.api.model.vo.experience.JobPositionSaveReq;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.service.experience.service.CompanyService;
import mianjingbay.forum.service.experience.service.ExperienceReadService;
import mianjingbay.forum.service.experience.service.ExperienceWriteService;
import mianjingbay.forum.service.experience.service.JobPositionService;
import io.swagger.annotations.Api;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Permission(role = UserRole.ADMIN)
@Api(value = "面经后台管理", tags = "面经后台管理")
@RequestMapping(path = {"/api/admin/experience/", "/admin/experience/"})
public class ExperienceAdminRestController {
    private final CompanyService companyService;
    private final JobPositionService jobPositionService;
    private final ExperienceReadService experienceReadService;
    private final ExperienceWriteService experienceWriteService;

    public ExperienceAdminRestController(CompanyService companyService, JobPositionService jobPositionService,
                                         ExperienceReadService experienceReadService,
                                         ExperienceWriteService experienceWriteService) {
        this.companyService = companyService;
        this.jobPositionService = jobPositionService;
        this.experienceReadService = experienceReadService;
        this.experienceWriteService = experienceWriteService;
    }

    @GetMapping(path = "company/list")
    public ResVo<List<CompanyDTO>> companies() {
        return ResVo.ok(companyService.list(false));
    }

    @PostMapping(path = "company/save")
    public ResVo<CompanyDTO> saveCompany(@RequestBody CompanySaveReq req) {
        return ResVo.ok(companyService.save(req));
    }

    @GetMapping(path = "job/list")
    public ResVo<List<JobPositionDTO>> positions() {
        return ResVo.ok(jobPositionService.list(false));
    }

    @PostMapping(path = "job/save")
    public ResVo<JobPositionDTO> savePosition(@RequestBody JobPositionSaveReq req) {
        return ResVo.ok(jobPositionService.save(req));
    }

    @GetMapping(path = "list")
    public ResVo<PageVo<ExperienceListItemDTO>> list(@RequestParam(required = false) Integer status,
                                                    @RequestParam(required = false) Integer page,
                                                    @RequestParam(required = false) Integer size) {
        ExperienceAdminSearchReq req = new ExperienceAdminSearchReq();
        req.setStatus(status);
        req.setPage(page);
        req.setSize(size);
        return ResVo.ok(experienceReadService.listAdmin(req));
    }

    @PostMapping(path = "review")
    public ResVo<String> review(@RequestBody ExperienceReviewReq req) {
        experienceWriteService.decide(req);
        return ResVo.ok();
    }

    @PostMapping(path = "delete")
    public ResVo<String> delete(@RequestBody ExperienceVersionReq req) {
        experienceWriteService.deleteByAdmin(req == null ? null : req.getArticleId(),
                req == null ? null : req.getExpectedVersion());
        return ResVo.ok();
    }
}
