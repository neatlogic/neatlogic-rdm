package neatlogic.module.rdm.auth;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.threadlocal.UserContext;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.auth.core.AuthActionChecker;
import neatlogic.framework.dao.mapper.UserMapper;
import neatlogic.framework.dependency.core.DependencyHandlerFactory;
import neatlogic.framework.dependency.core.IDependencyHandler;
import neatlogic.framework.dto.AuthenticationInfoVo;
import neatlogic.framework.dto.UserAuthVo;
import neatlogic.framework.dto.UserVo;
import neatlogic.framework.rdm.auth.label.PROJECT_MANAGE;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectUserTypeVo;
import neatlogic.framework.rdm.dto.ProjectUserVo;
import neatlogic.framework.rdm.dto.ProjectVo;
import neatlogic.framework.rdm.enums.ProjectUserType;
import neatlogic.framework.rdm.event.IRdmEventRuntimeCapability;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.framework.rdm.event.RdmTemplateEventService;
import neatlogic.framework.rdm.exception.ProjectNotAuthDeleteException;
import neatlogic.framework.rdm.exception.ProjectNotAuthException;
import neatlogic.framework.rdm.exception.ProjectNotFoundException;
import neatlogic.framework.rdm.exception.RdmNotifyPolicyConfigInvalidException;
import neatlogic.framework.rdm.notify.core.IRdmNotifyPolicyHandler;
import neatlogic.module.rdm.api.project.CloseProjectApi;
import neatlogic.module.rdm.api.project.DeleteProjectApi;
import neatlogic.module.rdm.api.project.SaveProjectApi;
import neatlogic.module.rdm.api.project.SaveProjectTemplateFromProjectApi;
import neatlogic.module.rdm.api.project.SaveProjectUserApi;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import neatlogic.module.rdm.dependency.NotifyPolicy2RdmTargetDependencyHandler;
import neatlogic.module.rdm.notify.core.RdmNotifyPolicyHandlerFactory;
import neatlogic.module.rdm.notify.handler.RdmProjectNotifyPolicyHandler;
import neatlogic.module.rdm.notify.service.RdmNotifyConfigServiceImpl;
import neatlogic.module.rdm.notify.service.RdmNotifyService;
import neatlogic.module.rdm.service.ProjectTemplateServiceImpl;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** 使用内存项目和权限记录验证配置授权，不访问数据库和实际通知渠道。 */
public class ProjectSettingsPermissionTest {
    private UserMapper originalMapper;
    private ProjectMapper originalProjectMapper;
    private ProjectMapper projectMapper;
    private final List<UserAuthVo> grants = new ArrayList<>();
    private final List<ProjectUserVo> additions = new ArrayList<>();
    private final ProjectVo project = JSON.parseObject("{id:1,name:'测试项目'}", ProjectVo.class);
    private ProjectVo updated;
    private Long deleted;

    /** 模拟普通账号，系统权限由每个用例单独指定。 */
    @Before
    public void prepare() throws Exception {
        Field projectMapperField = ProjectAuthManager.class.getDeclaredField("projectMapper");
        projectMapperField.setAccessible(true);
        originalProjectMapper = (ProjectMapper) projectMapperField.get(null);
        // 三种角色校验入口均使用同一份项目成员数据。
        projectMapper = createProjectMapper();
        new ProjectAuthManager(projectMapper);
        Field field = AuthActionChecker.class.getDeclaredField("userMapper");
        field.setAccessible(true);
        originalMapper = (UserMapper) field.get(null);
        new AuthActionChecker().setUserMapper((UserMapper) Proxy.newProxyInstance(UserMapper.class.getClassLoader(),
                new Class<?>[]{UserMapper.class}, (proxy, method, args) -> {
                    if ("searchUserAllAuthByUserAuth".equals(method.getName())) {
                        return grants;
                    }
                    throw new AssertionError(method.getName());
                }));
        UserVo user = new UserVo();
        user.setUuid("tester");
        user.setUserId("tester");
        user.setIsSuperAdmin(false);
        UserContext.init(user, new AuthenticationInfoVo("tester"), "+08:00");
    }

    /** 恢复静态依赖，避免污染后续用例。 */
    @After
    public void reset() {
        new ProjectAuthManager(originalProjectMapper);
        new AuthActionChecker().setUserMapper(originalMapper);
        if (UserContext.get() != null) {
            UserContext.get().release();
        }
    }

    /** 只接受项目读写操作，其他依赖调用视为用例失败。 */
    private ProjectMapper createProjectMapper() {
        return (ProjectMapper) Proxy.newProxyInstance(ProjectMapper.class.getClassLoader(), new Class<?>[]{ProjectMapper.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getProjectByAppId":
                        case "getProjectByIssueId":
                        case "getProjectById": return project.getId().equals(args[0]) ? project : null;
                        case "checkProjectNameIsExists": return 0;
                        case "updateProject": updated = (ProjectVo) args[0]; break;
                        case "deleteProjectById": deleted = (Long) args[0]; break;
                        case "deleteProjectUserByProjectId": additions.clear(); break;
                        case "insertProjectUser": additions.add((ProjectUserVo) args[0]); break;
                        default: throw new AssertionError(method.getName());
                    }
                    return null;
                });
    }

    /** 接口与角色校验共用内存项目，通知由测试替身接收。 */
    private <T> T api(T api) throws Exception {
        Field field = api.getClass().getDeclaredField("projectMapper");
        field.setAccessible(true);
        field.set(api, projectMapper);
        Field notify = api.getClass().getDeclaredField("rdmNotifyService");
        notify.setAccessible(true);
        notify.set(api, (RdmNotifyService) (context, trigger) -> {});
        return api;
    }

    /** 未加入项目的管理员能保存两种成员变更，管理员不自动成为成员。 */
    @Test
    public void managerCanConfigureWithoutJoining() throws Exception {
        grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
        JSONObject form = JSON.parseObject("{id:1,templateId:2,name:'测试项目',userList:["
                + "{userId:'user#other',userTypeList:[{userType:'member'}]}]}");
        api(new SaveProjectApi()).myDoService(form);
        assertNotNull(updated);
        assertEquals("other", additions.get(0).getUserId());
        api(new SaveProjectUserApi()).myDoService(JSON.parseObject(
                "{projectId:1,userType:'leader',userIdList:['user#another']}"));
        assertEquals(2, additions.size());
        assertEquals("another", additions.get(1).getUserId());
        assertTrue(ProjectAuthManager.canDeleteProject(project));
        assertFalse(project.getIsMember() || project.getIsLeader() || project.getIsOwner());
        assertFalse(ProjectAuthManager.checkProjectAuth(project.getId(), ProjectUserType.LEADER, ProjectUserType.OWNER));
        assertThrows(ProjectNotFoundException.class, () -> api(new SaveProjectApi()).myDoService(JSON.parseObject("{id:2}")));
    }

    /** 项目不存在时，无论用户是否具备项目管理权限，都应抛出项目不存在异常。 */
    @Test
    public void missingProjectThrowsBeforePermissionCheck() {
        assertThrows(ProjectNotFoundException.class, () -> ProjectAuthManager.canManageSettings(null));
        assertThrows(ProjectNotFoundException.class, () -> ProjectAuthManager.canDeleteProject(null));
        grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
        assertThrows(ProjectNotFoundException.class, () -> ProjectAuthManager.canManageSettings(null));
        assertThrows(ProjectNotFoundException.class, () -> ProjectAuthManager.canDeleteProject(null));
    }

    /** 关闭和删除项目共用存在性校验，异常仍包含原接口查询的项目 ID。 */
    @Test
    public void missingProjectKeepsRequestedId() {
        grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
        JSONObject request = JSON.parseObject("{id:42}");
        String expected = new ProjectNotFoundException(42L).getMessage();
        assertEquals(expected, assertThrows(ProjectNotFoundException.class,
                () -> api(new CloseProjectApi()).myDoService(request)).getMessage());
        assertEquals(expected, assertThrows(ProjectNotFoundException.class,
                () -> api(new DeleteProjectApi()).myDoService(request)).getMessage());
        assertNull(updated);
        assertNull(deleted);
    }

    /** 负责人可配置但不能删除，所有人保留删除权限。 */
    @Test
    public void onlyOwnersCanDeleteWithoutSystemPermission() throws Exception {
        setRole("leader");
        assertTrue(ProjectAuthManager.canManageSettings(project));
        assertFalse(ProjectAuthManager.canDeleteProject(project));
        assertThrows(ProjectNotAuthDeleteException.class,
                () -> api(new DeleteProjectApi()).myDoService(JSON.parseObject("{id:1}")));
        setRole("owner");
        assertTrue(ProjectAuthManager.canManageSettings(project));
        assertTrue(ProjectAuthManager.canDeleteProject(project));
    }

    /** 三个入口均只能匹配传入的角色，不能从负责人贯穿到成员，或从成员贯穿到所有人。 */
    @Test
    public void checkAuthMatchesOnlyRequestedRoles() {
        for (ProjectUserType actual : ProjectUserType.values()) {
            setRole(actual.getValue());
            for (ProjectUserType requested : ProjectUserType.values()) {
                String scenario = actual + " / " + requested;
                assertEquals(scenario, actual == requested, ProjectAuthManager.checkProjectAuth(1L, requested));
                assertEquals(scenario, actual == requested, ProjectAuthManager.checkAppAuth(1L, requested));
                assertEquals(scenario, actual == requested, ProjectAuthManager.checkIssueAuth(1L, requested));
            }
        }
    }

    /** 多角色按任一匹配授权，角色顺序不影响结果，显式包含成员的业务权限保持不变。 */
    @Test
    public void checkAuthAcceptsAnyExplicitRole() {
        setRole("member");
        assertFalse(ProjectAuthManager.checkProjectAuth(1L, ProjectUserType.LEADER, ProjectUserType.OWNER));
        assertFalse(ProjectAuthManager.checkProjectAuth(1L, ProjectUserType.OWNER, ProjectUserType.LEADER));
        assertTrue(ProjectAuthManager.checkAppAuth(1L, ProjectUserType.LEADER, ProjectUserType.OWNER, ProjectUserType.MEMBER));
        assertTrue(ProjectAuthManager.checkIssueAuth(1L, ProjectUserType.OWNER, ProjectUserType.MEMBER));
        setRole("owner");
        assertTrue(ProjectAuthManager.checkProjectAuth(1L, ProjectUserType.LEADER, ProjectUserType.OWNER));
        setRole("leader");
        assertTrue(ProjectAuthManager.checkProjectAuth(1L, ProjectUserType.OWNER, ProjectUserType.LEADER));
    }

    /** 校验项目保存、配置和删除各自声明的权限，覆盖无角色、单角色及多角色用户。 */
    @Test
    public void projectOperationsRespectRoleScope() throws Exception {
        SaveProjectApi save = api(new SaveProjectApi());
        SaveProjectUserApi add = api(new SaveProjectUserApi());
        for (String roles : List.of("", "member", "leader", "owner", "member,leader",
                "member,owner", "leader,owner", "member,leader,owner")) {
            project.setUserList(List.of());
            if (!roles.isEmpty()) {
                setRole(roles.split(","));
            }
            boolean canSave = project.getIsOwner() || project.getIsLeader();
            JSONObject form = JSON.parseObject("{id:1,templateId:2,name:'测试项目'}");
            if (canSave) {
                assertEquals(roles, project.getId(), save.myDoService(form));
            } else {
                assertThrows(roles, ProjectNotAuthException.class, () -> save.myDoService(form));
            }
            assertEquals(roles, project.getIsOwner() || project.getIsLeader(), ProjectAuthManager.canManageSettings(project));
            assertEquals(roles, project.getIsOwner(), ProjectAuthManager.canDeleteProject(project));
            // 独立成员接口沿用原入口授权，不新增项目角色限制。
            additions.clear();
            add.myDoService(JSON.parseObject("{projectId:1,userType:'member',userIdList:['user#other']}"));
            assertEquals(roles, 1, additions.size());
        }
    }

    /** 普通成员不能读写通知配置，有配置权限的用户可进入参数校验，不写入真实策略。 */
    @Test
    @SuppressWarnings("unchecked")
    public void notificationSettingsRequireManagementAccess() throws Exception {
        RdmNotifyConfigServiceImpl service = new RdmNotifyConfigServiceImpl();
        Field mapper = RdmNotifyConfigServiceImpl.class.getDeclaredField("projectMapper");
        mapper.setAccessible(true);
        mapper.set(service, projectMapper);
        Field registry = RdmNotifyPolicyHandlerFactory.class.getDeclaredField("HANDLER_MAP");
        registry.setAccessible(true);
        Map<String, IRdmNotifyPolicyHandler> handlers = (Map<String, IRdmNotifyPolicyHandler>) registry.get(null);
        IRdmNotifyPolicyHandler original = handlers.put("project", new RdmProjectNotifyPolicyHandler());
        try {
            setRole("member");
            assertThrows(ProjectNotAuthException.class, () -> service.getConfig("project", 1L));
            assertThrows(ProjectNotAuthException.class, () -> service.saveConfig("project", 1L, null));
            for (String role : List.of("owner", "leader")) {
                setRole(role);
                assertThrows(RdmNotifyPolicyConfigInvalidException.class, () -> service.saveConfig("project", 1L, null));
            }
            project.setUserList(List.of());
            grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
            assertThrows(RdmNotifyPolicyConfigInvalidException.class, () -> service.saveConfig("project", 1L, null));
        } finally {
            if (original == null) {
                handlers.remove("project");
            } else {
                handlers.put("project", original);
            }
        }
    }

    /** 模板权限不代替项目配置权限。 */
    @Test
    public void templatePermissionRemainsIndependent() throws Exception {
        assertEquals(PROJECT_TEMPLATE_MANAGE.class,
                SaveProjectTemplateFromProjectApi.class.getAnnotation(AuthAction.class).action());
        grants.add(new UserAuthVo("tester", PROJECT_TEMPLATE_MANAGE.class.getSimpleName()));
        assertFalse(ProjectAuthManager.canManageSettings(project));
        assertThrows(ProjectNotAuthException.class, () -> api(new SaveProjectApi()).myDoService(JSON.parseObject("{id:1}")));
        setRole("member");
        assertFalse(ProjectAuthManager.canDeleteProject(project));
        assertTrue(additions.isEmpty());
        assertNull(updated);
        grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
        assertTrue(ProjectAuthManager.canManageSettings(project));
    }

    /** 内存项目不包含任何应用，依赖清理和项目删除仅写入测试替身。 */
    @Test
    @SuppressWarnings("unchecked")
    public void managerCanCloseAndDeleteOutsideProject() throws Exception {
        grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
        JSONObject request = JSON.parseObject("{id:1}");
        project.setIsClose(0);
        api(new CloseProjectApi()).myDoService(request);
        assertEquals(Integer.valueOf(1), updated.getIsClose());
        DeleteProjectApi delete = api(new DeleteProjectApi());
        Field apps = DeleteProjectApi.class.getDeclaredField("appMapper");
        apps.setAccessible(true);
        apps.set(delete, Proxy.newProxyInstance(AppMapper.class.getClassLoader(), new Class<?>[]{AppMapper.class},
                (proxy, method, args) -> List.of()));
        Field handlers = DependencyHandlerFactory.class.getDeclaredField("componentMap");
        handlers.setAccessible(true);
        Map<String, IDependencyHandler> registry = (Map<String, IDependencyHandler>) handlers.get(null);
        String key = NotifyPolicy2RdmTargetDependencyHandler.class.getSimpleName();
        IDependencyHandler original = registry.put(key, (IDependencyHandler) Proxy.newProxyInstance(
                IDependencyHandler.class.getClassLoader(), new Class<?>[]{IDependencyHandler.class},
                (proxy, method, args) -> 0));
        try {
            delete.myDoService(request);
            assertEquals(project.getId(), deleted);
        } finally {
            if (original == null) {
                registry.remove(key);
            } else {
                registry.put(key, original);
            }
        }
    }

    /** 同时具备两项系统权限时，允许项目外用户另存包含事件规则的项目。 */
    @Test
    public void templateWithEventsRequiresBothPermissions() throws Exception {
        Class<?>[] contracts = {IRdmEventRuntimeCapability.class, RdmTemplateEventService.class};
        Field provider = RdmEventRuntimeCapabilityFactory.class.getDeclaredField("capability");
        provider.setAccessible(true);
        Object original = provider.get(null);
        ProjectTemplateServiceImpl service = new ProjectTemplateServiceImpl() {
            /** 只验证到达模板保存步骤，不写入模板。 */
            @Override
            public Long saveTemplate(ProjectTemplateVo template, boolean isNew) {
                return 11L;
            }
        };
        for (Field field : ProjectTemplateServiceImpl.class.getDeclaredFields()) {
            if (field.isAnnotationPresent(javax.annotation.Resource.class)) {
                field.setAccessible(true);
                Class<?> type = field.getType();
                field.set(service, Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                        (proxy, method, args) -> "hasProjectEvents".equals(method.getName()) ? true : null));
            }
        }
        project.setAppList(List.of());
        try {
            RdmEventRuntimeCapabilityFactory.register((IRdmEventRuntimeCapability) Proxy.newProxyInstance(
                    getClass().getClassLoader(), contracts, (proxy, method, args) -> true));
            grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
            AuthAction required = SaveProjectTemplateFromProjectApi.class.getAnnotation(AuthAction.class);
            assertFalse(AuthActionChecker.check(required.action()));
            grants.clear();
            grants.add(new UserAuthVo("tester", PROJECT_TEMPLATE_MANAGE.class.getSimpleName()));
            assertTrue(AuthActionChecker.check(required.action()));
            assertThrows(ProjectNotAuthException.class, () -> service.saveFromProject(project, "模板"));
            grants.add(new UserAuthVo("tester", PROJECT_MANAGE.class.getSimpleName()));
            assertEquals(Long.valueOf(11L), service.saveFromProject(project, "模板").getId());
        } finally {
            provider.set(null, original);
        }
    }

    /** 用项目实际成员关系计算角色。 */
    private void setRole(String... roles) {
        List<ProjectUserTypeVo> types = new ArrayList<>();
        for (String role : roles) {
            ProjectUserTypeVo type = new ProjectUserTypeVo();
            type.setUserType(role);
            types.add(type);
        }
        ProjectUserVo user = new ProjectUserVo();
        user.setUserId("tester");
        user.setUserTypeList(types);
        project.setUserList(new ArrayList<>(List.of(user)));
    }
}
