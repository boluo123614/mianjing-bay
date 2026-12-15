package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

import java.util.List;

@Data
public class ExperienceOptionsDTO {
    private List<CompanyDTO> companies;
    private List<JobPositionDTO> positions;
    private List<ExperienceOptionDTO> recruitTypes;
    private List<ExperienceOptionDTO> seasons;
    private List<ExperienceOptionDTO> results;
    private List<ExperienceOptionDTO> stages;
    private List<ExperienceOptionDTO> jobCategories;
}
