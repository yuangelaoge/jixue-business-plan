import { DataLoadError } from '@/components/DataLoadError';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Col, Row, Space, Statistic, Table, Typography } from 'antd';
import { BookOutlined, TeamOutlined, UserOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { adminApi } from '@/api/admin.api';
import { WorkspaceDashboardSkeleton } from '@/components/skeletons/PageSkeletons';
import { Role } from '@/types/enums';

const { Title, Text } = Typography;

export default function AdminDashboard() {
  const nav = useNavigate();
  const teachersQuery = useQuery({
    queryKey: ['admin-users', 'dashboard', Role.TEACHER],
    queryFn: () => adminApi.listUsers({ role: Role.TEACHER }),
  });
  const studentsQuery = useQuery({
    queryKey: ['admin-users', 'dashboard', Role.STUDENT],
    queryFn: () => adminApi.listUsers({ role: Role.STUDENT }),
  });
  const coursesQuery = useQuery({
    queryKey: ['admin-courses', 'dashboard'],
    queryFn: () => adminApi.listCourses(),
  });
  const teachers = teachersQuery.data;
  const students = studentsQuery.data;
  const courses = coursesQuery.data;

  const pageLoadError = teachersQuery.error || studentsQuery.error || coursesQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void teachersQuery.refetch(); void studentsQuery.refetch(); void coursesQuery.refetch(); }} />;

  if (teachersQuery.isLoading || studentsQuery.isLoading || coursesQuery.isLoading) {
    return <WorkspaceDashboardSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 16, flexWrap: 'wrap', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>管理工作台</Title>
          <Text type="secondary">在这里创建账号、分配课程，并维护教师与学生名册。</Text>
        </div>
        <Space wrap>
          <Button onClick={() => nav('/a/users')}>管理用户</Button>
          <Button type="primary" onClick={() => nav('/a/courses')}>管理课程</Button>
        </Space>
      </div>

      <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
        <Col xs={24} md={8}>
          <Card>
            <Statistic title="教师数" value={teachers?.total || 0} prefix={<UserOutlined />} />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic title="学生数" value={students?.total || 0} prefix={<TeamOutlined />} />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic title="课程数" value={courses?.total || 0} prefix={<BookOutlined />} />
          </Card>
        </Col>
      </Row>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(340px, 1fr))', gap: 20 }}>
        <Card title="最近课程">
          <Table
            rowKey="id"
            pagination={false}
            dataSource={courses?.records.slice(0, 6) || []}
            columns={[
              { title: '课程', dataIndex: 'name' },
              { title: '学期', dataIndex: 'term', render: (value: string | null) => value || '-' },
              { title: '教师', dataIndex: 'teacherName', render: (value: string) => value || '-' },
              { title: '学生数', dataIndex: 'studentCount', width: 110 },
            ]}
          />
        </Card>

        <Card title="快捷操作">
          <div style={{ display: 'grid', gap: 14 }}>
            <QuickAction
              title="新增教师或学生"
              description="创建新账号后，可立即用于课程分配。"
              actionLabel="打开用户管理"
              onClick={() => nav('/a/users')}
            />
            <QuickAction
              title="新建课程"
              description="选择 1 名教师和多名已有学生，一次保存完整课程名册。"
              actionLabel="打开课程管理"
              onClick={() => nav('/a/courses')}
            />
          </div>
        </Card>
      </div>
    </div>
  );
}

function QuickAction(props: { title: string; description: string; actionLabel: string; onClick: () => void }) {
  return (
    <div style={{ border: '1px solid var(--border-soft)', borderRadius: 12, padding: 16, background: '#F8FAFC' }}>
      <div style={{ fontSize: 15, fontWeight: 600, marginBottom: 6 }}>{props.title}</div>
      <div style={{ fontSize: 13, color: 'var(--text-muted)', lineHeight: 1.6, marginBottom: 12 }}>{props.description}</div>
      <Button
        onClick={props.onClick}
        style={{
          background: '#ECFEFF',
          borderColor: '#14B8A6',
          color: '#0F766E',
          fontWeight: 600,
          boxShadow: 'none',
        }}
      >
        {props.actionLabel}
      </Button>
    </div>
  );
}
