package mianjingbay.forum.service.experience.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.CompanyDTO;
import mianjingbay.forum.api.model.vo.experience.CompanySaveReq;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSearchOutboxMapper;
import mianjingbay.forum.service.experience.support.ExperienceNameNormalizer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class CompanyService {
    private final CompanyMapper companyMapper;

    private final ExperienceSearchOutboxMapper searchOutbox;

    public CompanyService(CompanyMapper companyMapper, ExperienceSearchOutboxMapper searchOutbox) {
        this.searchOutbox = searchOutbox;
        this.companyMapper = companyMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public CompanyDTO save(CompanySaveReq req) {
        if (req == null || req.getName() == null || req.getName().trim().isEmpty()) {
            throw invalid("公司名称不能为空");
        }
        String display = req.getName().trim();
        String normalized = ExperienceNameNormalizer.normalize(display);
        if (normalized.isEmpty() || display.length() > 120 || normalized.length() > 160) {
            throw invalid("公司名称长度不合法");
        }
        CompanyDO same = companyMapper.selectOne(Wrappers.<CompanyDO>lambdaQuery()
                .eq(CompanyDO::getNormalizedName, normalized));
        if (req.getId() != null) {
            CompanyDO stored = companyMapper.selectById(req.getId());
            if (stored == null) {
                throw invalid("公司不存在");
            }
            if (same != null && !same.getId().equals(stored.getId())) {
                throw duplicate();
            }
            boolean reindex = !display.equals(stored.getCompanyName());
            stored.setCompanyName(display);
            stored.setNormalizedName(normalized);
            if (req.getEnabled() != null) {
                stored.setEnabled(req.getEnabled() ? 1 : 0);
            }
            try {
                companyMapper.updateById(stored);
            } catch (DuplicateKeyException conflict) {
                throw duplicate();
            }
            if (reindex) searchOutbox.refreshCompany(stored.getId());
            return toDto(stored);
        }
        if (same != null) {
            throw duplicate();
        }
        CompanyDO created = new CompanyDO();
        created.setCompanyName(display);
        created.setNormalizedName(normalized);
        created.setEnabled(req.getEnabled() == null || req.getEnabled() ? 1 : 0);
        try {
            companyMapper.insert(created);
        } catch (DuplicateKeyException conflict) {
            throw duplicate();
        }
        return toDto(created);
    }

    public List<CompanyDTO> list(boolean enabledOnly) {
        List<CompanyDO> rows = companyMapper.selectList(Wrappers.<CompanyDO>lambdaQuery()
                .eq(enabledOnly, CompanyDO::getEnabled, 1)
                .orderByAsc(CompanyDO::getCompanyName)
                .orderByAsc(CompanyDO::getId));
        List<CompanyDTO> result = new ArrayList<>(rows.size());
        for (CompanyDO row : rows) {
            result.add(toDto(row));
        }
        return result;
    }

    public CompanyDO find(Long id) {
        return id == null ? null : companyMapper.selectById(id);
    }

    private CompanyDTO toDto(CompanyDO row) {
        CompanyDTO dto = new CompanyDTO();
        dto.setId(row.getId());
        dto.setName(row.getCompanyName());
        dto.setEnabled(row.getEnabled() != null && row.getEnabled() == 1);
        return dto;
    }

    private RuntimeException duplicate() {
        return invalid("公司名称已存在，请选择已有公司或使用可区分的名称");
    }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }
}
