package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateSyncMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/** 仅在新建的临时空库中验证真实建表脚本及任务 Mapper。 */
public class ProjectTemplateSyncPersistenceTest {
    /** 传入临时实例地址、租户升级脚本及同步 Mapper 路径。 */
    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !args[0].matches("jdbc:mysql://127[.]0[.]0[.]1:(?!3306/)[0-9]+/rdm_sync_test([?].*)?")) {
            throw new IllegalArgumentException("仅允许本地临时空库");
        }
        UnpooledDataSource ds = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", args[0], "root", "");
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            try (ResultSet rows = s.executeQuery("show tables")) {
                if (rows.next()) {
                    throw new IllegalStateException("必须使用空库");
                }
            }
            for (String statement : Files.readString(Paths.get(args[1])).split(";")) {
                if (!statement.trim().isEmpty()) {
                    s.execute(statement);
                }
            }
            s.execute("create table user(uuid varchar(64), user_name varchar(64))");
            s.execute("create table rdm_project(id bigint,template_id bigint,name varchar(100),is_close int)");
            s.execute("create table rdm_project_user(project_id bigint,user_id varchar(64),user_type varchar(32))");
            s.execute("insert into rdm_project values(1,3,'A',0),(2,3,'B',1),(3,4,'C',0)");
        }
        Configuration config = new Configuration(new Environment("sync", new JdbcTransactionFactory(),ds));
        try (Reader xml = Files.newBufferedReader(Paths.get(args[2]))) {
            new XMLMapperBuilder(xml, config, args[2], config.getSqlFragments()).parse();
        }
        SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(config);
        try (SqlSession session = factory.openSession(true); SqlSession contender = factory.openSession(true)) {
            ProjectTemplateSyncMapper mapper = session.getMapper(ProjectTemplateSyncMapper.class);
            ProjectTemplateSyncMapper second = contender.getMapper(ProjectTemplateSyncMapper.class);
            JSONObject task = JSONObject.parseObject("{taskId:20,templateId:3,operatorUuid:'admin',templateName:'模板',snapshot:'{}',"
                    + "totalCount:2,worker:'a',offset:0,pageSize:10,step:'prepare',selection:'{}'}");
            assert mapper.countProjects(task) == 2;
            assert mapper.projects(task).get(1).getIntValue("isClosed") == 1;
            assert mapper.project(3L,3L,false) == null;
            assert mapper.project(3L,1L,true).getString("name").equals("A");
            mapper.addTask(task);
            for (int i = 1; i <= 2; i++) {
                task.put("projectId", i);
                task.put("name", "项目" + i);
                mapper.addProject(task);
            }
            assert mapper.active(3L) == 20L;
            assert mapper.pending().size() == 1;
            assert mapper.claim(task) == 1;
            JSONObject other = new JSONObject(task);
            other = JSONObject.parseObject(other.toJSONString());
            other.put("worker", "b");
            assert second.claim(other) == 0;
            assert mapper.owned(task).getString("snapshot").equals("{}");
            assert mapper.next(task).getLong("projectId") == 1L;
            task.put("projectId", 1);
            assert mapper.startProject(task) > 0;
            // 模拟执行节点失去心跳，接管后旧执行者不再拥有写入资格。
            try (Statement s = session.getConnection().createStatement()) {
                s.execute("update rdm_project_template_sync_task set heartbeat=now()-interval 10 minute");
            }
            assert second.claim(other) == 1;
            assert mapper.owned(task) == null;
            assert mapper.startProject(task) == 0;
            task.put("worker", "b");
            assert mapper.next(task).getLong("projectId") == 1L;
            task.put("status","success");
            task.put("type","event");
            task.put("action","update");
            task.put("key","event:story:UPDATE:a");
            task.put("id",4L);
            task.put("beforeJson","{}");
            mapper.addDetail(task);
            task.put("events", false);
            assert mapper.countDetails(task) == 0;
            task.put("events", true);
            assert mapper.countDetails(task) == 1;
            assert mapper.details(task).get(0).getString("beforeJson").equals("{}");
            assert mapper.finishProject(task) == 1;
            assert mapper.finishStep(task) == 1;
            assert mapper.finishProject(task) == 0;
            assert mapper.next(task).getLong("projectId") == 2L;
            task.put("projectId", 2);
            task.put("status","failed");
            task.put("error","项目已关闭");
            assert mapper.startProject(task) > 0;
            assert mapper.finishProject(task) == 1;
            assert mapper.finishStep(task) == 1;
            assert mapper.progress(20L).size() == 2;
            assert mapper.task(20L).getString("status").equals("partial");
            assert mapper.tasks(task).get(0).getIntValue("successCount") == 1;
            assert mapper.countTasks(3L) == 1;
            assert mapper.failures(20L).get(0).getLong("projectId") == 2L;
            assert mapper.active(3L) == null;
        }
        System.out.println("项目模板同步持久化、并发接管、审计、部分失败和重试筛选通过");
    }
}
