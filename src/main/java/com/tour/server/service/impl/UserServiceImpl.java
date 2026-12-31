package com.tour.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.dto.request.*;
import com.tour.server.dto.response.LoginResponse;
import com.tour.server.dto.response.UserCardResponse;
import com.tour.server.dto.response.UserLetterGroupResponse;
import com.tour.server.entity.Role;
import com.tour.server.entity.Tag;
import com.tour.server.entity.User;
import com.tour.server.entity.UserRole;
import com.tour.server.entity.UserTag;
import com.tour.server.entity.UploadFile;
import com.tour.server.mapper.*;
import com.tour.server.security.LoginUser;
import com.tour.server.security.JwtUtil;
import com.tour.server.service.FileStorageService;
import com.tour.server.service.TagService;
import com.tour.server.service.UserService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.tour.server.utils.SurnamePinyinUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;
    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserTagMapper userTagMapper;
    private final UploadFileMapper uploadFileMapper;
    private final JwtUtil jwtUtil;
    private final FileStorageService fileStorageService;
    private final TagService tagService;

    /**
     * 验证码缓存（单机内存；生产可换 Redis）：5 分钟过期 + 容量上限。
     * 该接口免认证，无界缓存可被恶意请求撑爆内存，Caffeine 负责过期清理与容量淘汰。
     */
    private static final Cache<String, String> CODE_CACHE = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(10_000)
            .build();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterRequest req) {
        // 唯一性校验
        LambdaQueryWrapper<User> q = new LambdaQueryWrapper<>();
        q.eq(User::getUserName, req.getUserName());
        if (userMapper.selectCount(q) > 0) {
            throw new BizException(ResultCode.DUPLICATE, "用户名已存在");
        }
        if (StringUtils.hasText(req.getPhone())) {
            LambdaQueryWrapper<User> pq = new LambdaQueryWrapper<>();
            pq.eq(User::getPhone, req.getPhone());
            if (userMapper.selectCount(pq) > 0) {
                throw new BizException(ResultCode.DUPLICATE, "手机号已存在");
            }
        }

        // 与旧系统一致：36 位大写 UUID（带横线）
        String salt = UUID.randomUUID().toString().toUpperCase();
        User user = new User();
        BeanUtils.copyProperties(req, user);
        if (StringUtils.hasText(req.getBirthDate())) {
            try { user.setBirthDate(LocalDate.parse(req.getBirthDate())); } catch (Exception ignored) {}
        }
        user.setSalt(salt);
        user.setPassword(encrypt(req.getPassword(), salt));
        user.setLoginEnabled(true);
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());
        userMapper.insert(user);

        // 默认角色 normal
        Role normal = roleMapper.selectOne(new LambdaQueryWrapper<Role>().eq(Role::getValue, "normal"));
        if (normal != null) {
            UserRole ur = new UserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(normal.getId());
            ur.setCreateTime(LocalDateTime.now());
            userRoleMapper.insert(ur);
        }
    }

    @Override
    public LoginResponse login(LoginRequest req) {
        // 验证码校验（强制：uuid / code 缺失或错误一律 40005，防止绕过验证码爆破密码）
        if (!checkVerifyCode(req.getUuid(), req.getCode())) {
            throw new BizException(ResultCode.CODE_ERROR);
        }
        // 账号支持用户名或手机号登录
        String account = req.getUserName();
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .and(w -> w.eq(User::getUserName, account).or().eq(User::getPhone, account))
                .last("LIMIT 1"));
        if (user == null || !Objects.equals(user.getPassword(), encrypt(req.getPassword(), user.getSalt()))) {
            throw new BizException(ResultCode.BAD_CREDENTIALS);
        }
        // 禁止登录的账号直接拒绝（40007，前端会提示"账号已被禁用"）
        if (Boolean.FALSE.equals(user.getLoginEnabled())) {
            throw new BizException(ResultCode.ACCOUNT_DISABLED);
        }

        List<String> roles = roleMapper.selectList(
                new LambdaQueryWrapper<Role>()
                        .in(Role::getId, userRoleMapper.selectRoleIdsByUserId(user.getId()))
        ).stream().map(Role::getValue).toList();

        String token = jwtUtil.generateToken(user.getId(), user.getUserName(), roles);
        return new LoginResponse(token);
    }

    @Override
    public com.tour.server.dto.response.VerifyCodeResponse generateVerifyCode() {
        // 生成 4 位图形验证码（干扰线 20 条）
        cn.hutool.captcha.LineCaptcha captcha = cn.hutool.captcha.CaptchaUtil.createLineCaptcha(120, 40, 4, 20);
        String id = UUID.randomUUID().toString().replace("-", "");
        String code = captcha.getCode();
        // Hutool 5.8 的 getImageBase64Data() 已包含 data:image/png;base64, 前缀
        String image = captcha.getImageBase64Data();
        CODE_CACHE.put(id, code);
        log.info("验证码 id={} code={}", id, code);
        return new com.tour.server.dto.response.VerifyCodeResponse(id, image);
    }

    @Override
    public boolean checkVerifyCode(String uuid, String code) {
        if (!StringUtils.hasText(uuid) || !StringUtils.hasText(code)) return false;
        String cached = CODE_CACHE.getIfPresent(uuid);
        if (cached == null) return false;
        if (cached.equalsIgnoreCase(code)) {
            CODE_CACHE.invalidate(uuid);
            return true;
        }
        return false;
    }

    @Override
    public void changePassword(String userId, ChangePasswordRequest req) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        if (!Objects.equals(user.getPassword(), encrypt(req.getOldPassword(), user.getSalt()))) {
            throw new BizException(ResultCode.PARAM_ERROR, "旧密码不正确");
        }
        user.setPassword(encrypt(req.getNewPassword(), user.getSalt()));
        user.setUpdateTime(LocalDateTime.now());
        userMapper.updateById(user);
    }

    @Override
    public User getUserInfo(String userId) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        fillRoles(user);
        fillAvatar(user);
        fillTags(user);
        fillAge(user);
        return user;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserInfo(String userId, UpdateProfileRequest req) {
        if (userMapper.selectById(userId) == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");

        // DTO 白名单字段复制：凭据/登录态/avatarFileId 不在白名单，天然无法通过此接口篡改
        User patch = new User();
        BeanUtils.copyProperties(req, patch); // birthDate String->LocalDate 类型不符自动跳过
        if (StringUtils.hasText(req.getBirthDate())) {
            try { patch.setBirthDate(LocalDate.parse(req.getBirthDate())); } catch (Exception ignored) {}
        }
        patch.setId(userId);
        patch.setUpdateTime(LocalDateTime.now());
        userMapper.updateById(patch); // null 字段不更新，保持原部分更新语义
    }

    /** 用户列表排序 key 白名单 -> 数据库列（key 不在白名单的直接忽略，防注入） */
    private static final Map<String, String> USER_ORDER_COLUMNS = Map.of(
            "age", "birth_date",
            "createTime", "create_time");

    @Override
    public IPage<User> listUsers(PageRequest req) {
        Page<User> page = new Page<>(req.safeCurrent(), req.safeSize());
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<User> q =
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        applyUserOrders(q, req.getOrders());
        IPage<User> result = userMapper.selectPage(page, q);
        result.getRecords().forEach(u -> { fillRoles(u); fillAvatar(u); fillTags(u); });
        return result;
    }

    /**
     * 应用用户列表排序（orders 按传入顺序逐个生效）：
     * age 按生日反向换算（年龄升序 = 生日降序），生日为空固定排最后；
     * createTime 即注册日期；白名单外的 key 忽略，全部无效或不传时默认注册时间倒序。
     */
    private void applyUserOrders(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<User> q,
                                 List<PageRequest.Order> orders) {
        int applied = 0;
        if (orders != null) {
            for (PageRequest.Order order : orders) {
                if (order == null || !StringUtils.hasText(order.getKey())) continue;
                String column = USER_ORDER_COLUMNS.get(order.getKey());
                if (column == null) continue;
                boolean asc = !"desc".equalsIgnoreCase(order.getOrder());
                if ("age".equals(order.getKey())) {
                    q.orderByAsc("birth_date IS NULL");   // 无生日的固定排最后
                    q.orderBy(true, !asc, column);        // 年龄升序 = 生日降序
                } else {
                    q.orderBy(true, asc, column);
                }
                applied++;
            }
        }
        if (applied == 0) q.orderByDesc("create_time");
    }

    /** 全部用户按姓氏首字母分组（通讯录样式） */
    @Override
    public List<UserLetterGroupResponse> listUsersGroupedByLetter() {
        List<User> users = userMapper.selectList(null);

        // 批量查角色关联与头像，避免逐用户 N+1
        List<UserRole> allUserRoles = userRoleMapper.selectList(null);
        Map<String, List<Long>> userIdRoleIds = new HashMap<>();
        Set<Long> allRoleIds = new HashSet<>();
        for (UserRole ur : allUserRoles) {
            userIdRoleIds.computeIfAbsent(ur.getUserId(), k -> new ArrayList<>()).add(ur.getRoleId());
            allRoleIds.add(ur.getRoleId());
        }
        Map<Long, String> roleValues = allRoleIds.isEmpty() ? Map.of()
                : roleMapper.selectBatchIds(allRoleIds).stream()
                    .collect(Collectors.toMap(Role::getId, Role::getValue));
        Set<String> avatarIds = users.stream().map(User::getAvatarFileId)
                .filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, UploadFile> avatarFiles = avatarIds.isEmpty() ? Map.of()
                : uploadFileMapper.selectBatchIds(avatarIds).stream()
                    .collect(Collectors.toMap(UploadFile::getId, f -> f));

        // 批量查用户-标签关联与标签，避免逐用户 N+1
        List<UserTag> allUserTags = userTagMapper.selectList(null);
        Map<String, List<String>> userIdTagIds = new HashMap<>();
        Set<String> allTagIds = new HashSet<>();
        for (UserTag ut : allUserTags) {
            userIdTagIds.computeIfAbsent(ut.getUserId(), k -> new ArrayList<>()).add(ut.getTagId());
            allTagIds.add(ut.getTagId());
        }
        Map<String, Tag> tagMap = tagService.listTagsByIds(allTagIds).stream()
                .collect(Collectors.toMap(Tag::getId, t -> t));

        // 组装卡片并按姓氏首字母分组
        Map<String, List<UserCardResponse>> grouped = new HashMap<>();
        for (User u : users) {
            String displayName = StringUtils.hasText(u.getName()) ? u.getName() : u.getUserName();
            UserCardResponse card = new UserCardResponse();
            card.setId(u.getId());
            card.setName(displayName);
            card.setSignature(u.getSignature());
            card.setRoles(userIdRoleIds.getOrDefault(u.getId(), List.of()).stream()
                    .map(roleValues::get).filter(Objects::nonNull).toList());
            card.setTags(userIdTagIds.getOrDefault(u.getId(), List.of()).stream()
                    .map(tagMap::get).filter(Objects::nonNull)
                    .sorted(Comparator.comparing(Tag::getSortOrder).thenComparing(Tag::getCreateTime))
                    .toList());
            if (StringUtils.hasText(u.getAvatarFileId())) {
                UploadFile f = avatarFiles.get(u.getAvatarFileId());
                if (f != null) {
                    User.ImageRef ref = new User.ImageRef();
                    ref.setId(f.getId());
                    ref.setUrl(fileStorageService.publicUrl(f.getPath()));
                    card.setAvatar(ref);
                }
            }
            grouped.computeIfAbsent(SurnamePinyinUtil.firstLetter(displayName), k -> new ArrayList<>()).add(card);
        }

        // 字母组按 A-Z 输出，无法识别的 # 组放最后；组内按姓名拼音排序
        List<UserLetterGroupResponse> result = new ArrayList<>();
        for (char c = 'A'; c <= 'Z'; c++) {
            appendLetterGroup(result, grouped.remove(String.valueOf(c)), String.valueOf(c));
        }
        appendLetterGroup(result, grouped.remove("#"), "#");
        return result;
    }

    /** 追加字母分组并对组内按姓名拼音排序；空组跳过 */
    private void appendLetterGroup(List<UserLetterGroupResponse> result, List<UserCardResponse> cards, String letter) {
        if (cards == null || cards.isEmpty()) return;
        cards.sort(Comparator.comparing(card -> SurnamePinyinUtil.sortKey(card.getName())));
        result.add(new UserLetterGroupResponse(letter, cards));
    }

    @Override
    public IPage<User> searchUsers(User query, Integer current, Integer size, List<PageRequest.Order> orders) {
        int cur = current == null || current < 1 ? 1 : current;
        int sz = size == null || size < 1 ? 10 : Math.min(size, PageRequest.MAX_PAGE_SIZE);
        // 字符串列名构建条件，便于与 listUsers 共用 applyUserOrders 的排序白名单
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<User> q =
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        if (StringUtils.hasText(query.getUserName())) q.like("user_name", query.getUserName());
        if (StringUtils.hasText(query.getPhone())) q.like("phone", query.getPhone());
        if (StringUtils.hasText(query.getEmail())) q.like("email", query.getEmail());
        if (StringUtils.hasText(query.getName())) q.like("name", query.getName());
        if (StringUtils.hasText(query.getSex())) q.eq("sex", query.getSex());
        if (StringUtils.hasText(query.getIdCard())) q.like("id_card", query.getIdCard());
        if (StringUtils.hasText(query.getProvince())) q.like("province", query.getProvince());
        if (StringUtils.hasText(query.getConstellation())) q.like("constellation", query.getConstellation());
        // 出生年份：按 birth_date 的年份匹配，{0} 占位符防注入
        if (query.getBirthYear() != null) q.apply("YEAR(birth_date) = {0}", query.getBirthYear());
        // 按标签筛选：先取拥有该标签的用户ID集合，无匹配直接返回空页
        if (StringUtils.hasText(query.getTagId())) {
            List<String> tagUserIds = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>()
                            .eq(UserTag::getTagId, query.getTagId()))
                    .stream().map(UserTag::getUserId).toList();
            if (tagUserIds.isEmpty()) {
                return new Page<>(cur, sz);
            }
            q.in("id", tagUserIds);
        }
        Page<User> page = new Page<>(cur, sz);
        applyUserOrders(q, orders);
        IPage<User> result = userMapper.selectPage(page, q);
        result.getRecords().forEach(u -> { fillRoles(u); fillAvatar(u); fillTags(u); });
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setUserRoles(String userId, List<Long> roleIds) {
        if (userMapper.selectById(userId) == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        userRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId));
        if (roleIds != null) {
            for (Long roleId : roleIds) {
                UserRole ur = new UserRole();
                ur.setUserId(userId);
                ur.setRoleId(roleId);
                ur.setCreateTime(LocalDateTime.now());
                userRoleMapper.insert(ur);
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setLoginEnabled(String userId, Boolean enabled) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        user.setLoginEnabled(enabled != null && enabled);
        user.setUpdateTime(LocalDateTime.now());
        userMapper.updateById(user);
    }

    @Override
    public User currentUser() {
        LoginUser lu = getCurrentLoginUser();
        return getUserInfo(lu.getUserId());
    }

    private LoginUser getCurrentLoginUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser lu)) {
            throw new BizException(ResultCode.UNAUTHORIZED);
        }
        return lu;
    }

    private void fillRoles(User user) {
        List<Long> roleIds = userRoleMapper.selectRoleIdsByUserId(user.getId());
        if (roleIds.isEmpty()) { user.setRoles(List.of()); return; }
        user.setRoles(roleMapper.selectList(new LambdaQueryWrapper<Role>().in(Role::getId, roleIds)));
    }

    private void fillAvatar(User user) {
        if (!StringUtils.hasText(user.getAvatarFileId())) return;
        UploadFile f = uploadFileMapper.selectById(user.getAvatarFileId());
        if (f != null) {
            User.ImageRef ref = new User.ImageRef();
            ref.setId(f.getId());
            ref.setUrl(fileStorageService.publicUrl(f.getPath()));
            user.setAvatar(ref);
        }
    }

    private void fillTags(User user) {
        user.setTags(tagService.listUserTags(user.getId()));
    }

    /** 年龄按生日换算为周岁；生日为空时为 null（与用户列表 age 排序同为生日换算口径） */
    private void fillAge(User user) {
        if (user.getBirthDate() == null) return;
        user.setAge(Period.between(user.getBirthDate(), LocalDate.now()).getYears());
    }

    @Override
    public byte[] exportUsersExcel() {
        List<User> users = userMapper.selectList(null);

        // 表头：列名 -> 字段 key
        Map<String, String> headers = com.tour.server.utils.ExcelExporter.headers(
                "用户ID", "id",
                "名称", "userName",
                "身份证号", "idCard",
                "手机号", "phone",
                "备用手机号", "phoneBackup",
                "抖音号", "douyinId",
                "邮箱", "email",
                "生日", "birthDate",
                "真实名称", "name",
                "性别", "sex",
                "学校", "school",
                "学历", "education",
                "专业", "major",
                "星座", "constellation",
                "地址", "address",
                "省", "province",
                "市", "city",
                "县/区", "counties",
                "注册时间", "createTime",
                "签名", "signature"
        );

        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : users) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", u.getId());
            row.put("userName", u.getUserName());
            row.put("idCard", u.getIdCard());
            row.put("phone", u.getPhone());
            row.put("phoneBackup", u.getPhoneBackup());
            row.put("douyinId", u.getDouyinId());
            row.put("email", u.getEmail());
            row.put("signature", u.getSignature());
            row.put("birthDate", u.getBirthDate());
            row.put("avatarFileId", u.getAvatarFileId());
            row.put("name", u.getName());
            row.put("sex", judgeSex(u.getSex()));
            row.put("school", u.getSchool());
            row.put("education", u.getEducation());
            row.put("major", u.getMajor());
            row.put("constellation", u.getConstellation());
            row.put("address", u.getAddress());
            row.put("province", u.getProvince());
            row.put("city", u.getCity());
            row.put("counties", u.getCounties());
            row.put("createTime", u.getCreateTime());
            rows.add(row);
        }
        return com.tour.server.utils.ExcelExporter.export(headers, rows);
    }

    private String judgeSex(String sex) {
        if (sex == null) return "未知";
        return switch (sex) {
            case "0" -> "女";
            case "1" -> "男";
            case "-1" -> "保密";
            default -> "未知";
        };
    }

    @Override
    public List<Map<String, Object>> cityCount(String name) {
        // 不传：按省分组
        if (!StringUtils.hasText(name)) {
            return countGroupBy("province", null, null);
        }

        String key = name.trim();
        // 传省：查该省下各市
        List<Map<String, Object>> result = countGroupBy("city", "province", key);
        if (result != null && !result.isEmpty()) return result;
        // 传市：查该市下各县
        result = countGroupBy("counties", "city", key);
        if (result != null && !result.isEmpty()) return result;
        // 传县/区：查该县人数
        return countGroupBy("counties", "counties", key);
    }

    /** 按 groupColumn 分组统计，可选 whereColumn = whereValue 过滤 */
    private List<Map<String, Object>> countGroupBy(String groupColumn, String whereColumn, String whereValue) {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<User> q =
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        q.select(groupColumn + " AS name, COUNT(*) AS value")
                .isNotNull(groupColumn)
                .ne(groupColumn, "")
                .groupBy(groupColumn);
        if (whereColumn != null) {
            q.eq(whereColumn, whereValue);
        }
        return userMapper.selectMaps(q);
    }

    /**
     * 密码加密：与旧系统 tour-service 的 getMd5Password 完全一致，
     * 否则迁移过来的存量用户无法登录。
     * 算法：MD5(salt + 密码 + salt) 循环 3 次，结果转大写（Spring DigestUtils）。
     */
    private String encrypt(String password, String salt) {
        String result = password;
        for (int i = 0; i < 3; i++) {
            result = org.springframework.util.DigestUtils
                    .md5DigestAsHex((salt + result + salt).getBytes())
                    .toUpperCase();
        }
        return result;
    }
}
