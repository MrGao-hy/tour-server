package com.tour.server.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tour.server.common.Result;
import com.tour.server.dto.request.*;
import com.tour.server.dto.response.LoginResponse;
import com.tour.server.dto.response.PageResponse;
import com.tour.server.dto.response.UserLetterGroupResponse;
import com.tour.server.entity.Role;
import com.tour.server.entity.UploadFile;
import com.tour.server.entity.User;
import com.tour.server.mapper.RoleMapper;
import com.tour.server.security.LoginUser;
import com.tour.server.service.DailyShareService;
import com.tour.server.service.UserService;
import com.tour.server.utils.SensitiveMaskUtil;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final DailyShareService dailyShareService;
    private final RoleMapper roleMapper;

    // ---------- 认证 ----------

    /** 注册：POST /api/user/register */
    @PostMapping("/user/register")
    public Result<Void> register(@Valid @RequestBody RegisterRequest req) {
        userService.register(req);
        return Result.ok();
    }

    /** 登录：POST /api/user/login */
    @PostMapping("/user/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.ok(userService.login(req));
    }

    /** 图形验证码：POST /api/user/login/verifyCode，返回 {id, image(base64)} */
    @PostMapping("/user/login/verifyCode")
    public Result<com.tour.server.dto.response.VerifyCodeResponse> verifyCode() {
        return Result.ok(userService.generateVerifyCode());
    }

    /** 修改密码：POST /api/user/change/password */
    @PostMapping("/user/change/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        userService.changePassword(currentUserId(), req);
        return Result.ok();
    }

    // ---------- 用户信息 ----------

    /** 用户信息：POST /api/user/info（查看他人时身份证/手机号脱敏，admin/manager 除外；生日换算为年龄返回） */
    @PostMapping("/user/info")
    public Result<User> userInfo(@RequestBody(required = false) UserIdVo vo) {
        String id = (vo != null && vo.getId() != null && !vo.getId().isBlank())
                ? vo.getId() : currentUserId();
        User user = userService.getUserInfo(id);
        // 查看自己或 admin/manager 可见完整敏感信息，其余一律脱敏
        if (!user.getId().equals(currentUserId()) && !canViewFullInfo()) {
            SensitiveMaskUtil.maskUser(user);
        }
        // 详情只返回年龄不返回生日（age 由 getUserInfo 按 birthDate 换算；birthDate 为 null 时序列化不输出）
        user.setBirthDate(null);
        return Result.ok(user);
    }

    /** 更新用户信息：POST /api/user/editInfo（白名单字段，可传 null 表示不更新） */
    @PostMapping("/user/editInfo")
    public Result<Void> editInfo(@RequestBody UpdateProfileRequest req) {
        userService.updateUserInfo(currentUserId(), req);
        return Result.ok();
    }

    /** 用户列表：POST /api/user/list （所有登录用户可查看；非 admin/manager 返回的身份证/手机号脱敏） */
    @PostMapping("/user/list")
    public Result<PageResponse<User>> userList(@RequestBody PageRequest req) {
        IPage<User> page = userService.listUsers(req);
        if (!canViewFullInfo()) page.getRecords().forEach(SensitiveMaskUtil::maskUser);
        return Result.ok(PageResponse.of(page));
    }

    /** 条件搜索：POST /api/user/search（分页；非 admin/manager 返回的身份证/手机号脱敏） */
    @PostMapping("/user/search")
    public Result<PageResponse<User>> search(@RequestBody UserSearchRequest req) {
        IPage<User> page = userService.searchUsers(req, req.getCurrent(), req.getSize(), req.getOrders());
        if (!canViewFullInfo()) page.getRecords().forEach(SensitiveMaskUtil::maskUser);
        return Result.ok(PageResponse.of(page));
    }

    /** 全部用户按姓氏首字母分组：GET /api/user/list/letter（通讯录样式） */
    @GetMapping("/user/list/letter")
    public Result<List<UserLetterGroupResponse>> userListByLetter() {
        return Result.ok(userService.listUsersGroupedByLetter());
    }

    /** 导出用户数据 Excel：GET /api/user/export（含身份证/手机号等敏感 PII，仅 admin/manager） */
    @GetMapping("/user/export")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public void exportUsers(HttpServletResponse response) throws IOException {
        byte[] data = userService.exportUsersExcel();
        String fileName = URLEncoder.encode("用户数据.xls", StandardCharsets.UTF_8);
        response.setContentType("application/vnd.ms-excel;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition", "attachment;filename=" + fileName);
        response.setContentLength(data.length);
        response.getOutputStream().write(data);
        response.getOutputStream().flush();
    }

    /** 注册人数地域分布：GET /api/user/city/count?name= */
    @GetMapping("/user/city/count")
    public Result<List<Map<String, Object>>> cityCount(@RequestParam(required = false) String name) {
        return Result.ok(userService.cityCount(name));
    }

    // ---------- 权限管理 ----------

    /** 角色列表：GET /api/role/list */
    @GetMapping("/role/list")
    public Result<List<Role>> roleList() {
        return Result.ok(roleMapper.selectList(null));
    }

    /** 设置用户角色：POST /api/userRole/set/limit */
    @PostMapping("/userRole/set/limit")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Void> setLimit(@RequestBody BindLimitRequest req) {
        List<Long> roleIds = req.getRoleIds();
        if ((roleIds == null || roleIds.isEmpty()) && req.getRoleId() != null) {
            roleIds = List.of(Long.valueOf(req.getRoleId()));
        }
        userService.setUserRoles(req.getUserId(), roleIds);
        return Result.ok();
    }

    /** 设置是否允许登录：POST /api/user/login/status */
    @PostMapping("/user/login/status")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Void> setLoginStatus(@RequestBody LoginStatusRequest req) {
        userService.setLoginEnabled(req.getUserId(), req.getLoginEnabled());
        return Result.ok();
    }

    // ---------- 文件 ----------

    /** 上传头像：POST /api/user/upload/avatar */
    @PostMapping("/user/upload/avatar")
    public Result<UploadFile> uploadAvatar(@RequestParam("file") MultipartFile file) {
        return Result.ok(dailyShareService.uploadAvatar(file, currentUserId()));
    }

    /** 删除文件：POST /api/file/delete */
    @PostMapping("/file/delete")
    public Result<Void> deleteFile(@RequestBody FileDeleteRequest req) {
        boolean admin = currentLoginUser().isAdmin();
        dailyShareService.deleteUpload(req.getId(), currentUserId(), admin);
        return Result.ok();
    }

    private String currentUserId() {
        return currentLoginUser().getUserId();
    }

    /** admin/manager 可见完整敏感信息（身份证、手机号） */
    private boolean canViewFullInfo() {
        LoginUser lu = currentLoginUser();
        return lu.hasRole("admin") || lu.hasRole("manager");
    }

    private LoginUser currentLoginUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser lu) return lu;
        return new LoginUser(); // SecurityConfig 已拦截未登录请求
    }

    // ---------- 内联 DTO ----------

    @lombok.Data
    public static class UserIdVo {
        private String id;
    }

    @lombok.Data
    public static class BindLimitRequest {
        private String userId;
        private String roleId;
        private List<Long> roleIds;
    }

    @lombok.Data
    public static class LoginStatusRequest {
        private String userId;
        private Boolean loginEnabled;
    }

    @lombok.Data
    public static class FileDeleteRequest {
        private String id;
        private String url;
    }
}
