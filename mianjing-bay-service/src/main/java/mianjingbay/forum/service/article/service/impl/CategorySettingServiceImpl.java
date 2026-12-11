package mianjingbay.forum.service.article.service.impl;

import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.article.CategoryReq;
import mianjingbay.forum.api.model.vo.article.SearchCategoryReq;
import mianjingbay.forum.api.model.vo.article.dto.CategoryDTO;
import mianjingbay.forum.core.util.NumUtil;
import mianjingbay.forum.service.article.conveter.ArticleConverter;
import mianjingbay.forum.service.article.conveter.CategoryStructMapper;
import mianjingbay.forum.service.article.repository.dao.CategoryDao;
import mianjingbay.forum.service.article.repository.entity.CategoryDO;
import mianjingbay.forum.service.article.repository.params.SearchCategoryParams;
import mianjingbay.forum.service.article.service.CategoryService;
import mianjingbay.forum.service.article.service.CategorySettingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 分类后台接口
 *
 * @author louzai
 * @date 2022-09-17
 */
@Service
public class CategorySettingServiceImpl implements CategorySettingService {

    @Autowired
    private CategoryDao categoryDao;

    @Autowired
    private CategoryService categoryService;

    @Override
    public void saveCategory(CategoryReq categoryReq) {
        CategoryDO categoryDO = CategoryStructMapper.INSTANCE.toDO(categoryReq);
        if (NumUtil.nullOrZero(categoryReq.getCategoryId())) {
            categoryDao.save(categoryDO);
        } else {
            categoryDO.setId(categoryReq.getCategoryId());
            categoryDao.updateById(categoryDO);
        }
        categoryService.refreshCache();
    }

    @Override
    public void deleteCategory(Integer categoryId) {
        CategoryDO categoryDO = categoryDao.getById(categoryId);
        if (categoryDO != null){
            categoryDao.removeById(categoryDO);
        }
        categoryService.refreshCache();
    }

    @Override
    public void operateCategory(Integer categoryId, Integer pushStatus) {
        CategoryDO categoryDO = categoryDao.getById(categoryId);
        if (categoryDO != null){
            categoryDO.setStatus(pushStatus);
            categoryDao.updateById(categoryDO);
        }
        categoryService.refreshCache();
    }

    @Override
    public PageVo<CategoryDTO> getCategoryList(SearchCategoryReq req) {
        // 转换
        SearchCategoryParams params = CategoryStructMapper.INSTANCE.toSearchParams(req);
        // 查询
        List<CategoryDTO> categoryDTOS = categoryDao.listCategory(params);
        Long totalCount = categoryDao.countCategory(params);
        return PageVo.build(categoryDTOS, params.getPageSize(), params.getPageNum(), totalCount);
    }
}
