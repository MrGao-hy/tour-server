package com.tour.server.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tour.server.dto.request.ChangePasswordRequest;
import com.tour.server.dto.request.LoginRequest;
import com.tour.server.dto.request.PageRequest;
import com.tour.server.dto.request.RegisterRequest;
import com.tour.server.dto.request.UpdateProfileRequest;
import com.tour.server.dto.response.LoginResponse;
import com.tour.server.entity.User;

import java.util.List;
import java.util.Map;

public interface UserService {

    /** 注册 */
    void register(RegisterRequest req);

    /** 登录，返回 token */
    LoginResponse login(LoginRequest req);

    /** 生成图形验证码，返回 id 与 base64 图片 */
    com.tour.server.dto.response.VerifyCodeResponse generateVerifyCode();

    /** 校验验证码 */
    boolean checkVerifyCode(String uuid, String code);

    /** 修改密码 */
    void changePassword(String userId, ChangePasswordRequest req);

    /** 用户信息（含角色、头像） */
    User getUserInfo(String userId);

    /** 更新用户信息（白名单字段，null 表示不更新） */
    void updateUserInfo(String userId, UpdateProfileRequest req);

    /** 分页用户列表 */
    IPage<User> listUsers(PageRequest req);

    /** 全部用户按姓氏首字母分组（通讯录样式，只含基础展示字段） */
    List<com.tour.server.dto.response.UserLetterGroupResponse> listUsersGroupedByLetter();

    /** 条件搜索（分页），orders 排序白名单同用户列表 */
    IPage<User> searchUsers(User query, Integer current, Integer size, List<PageRequest.Order> orders);

    /** 设置用户角色（全量替换） */
    void setUserRoles(String userId, List<Long> roleIds);

    /** 设置是否允许登录（禁用后已签发 token 也会立即失效） */
    void setLoginEnabled(String userId, Boolean enabled);

    /** 当前登录用户 */
    User currentUser();

    /** 导出所有用户数据为 Excel(xls)，返回文件字节 */
    byte[] exportUsersExcel();

    /** 查询注册人数地域分布：不传查各省，传省查各市，传市查各县，传县查该县人数 */
    List<Map<String, Object>> cityCount(String name);
}
