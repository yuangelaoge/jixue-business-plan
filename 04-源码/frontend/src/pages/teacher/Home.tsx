import { DataLoadError } from '@/components/DataLoadError';
import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Empty, Progress, Space, Table, Tag, Typography } from 'antd';
import { BookOutlined, FileTextOutlined, PlusOutlined, TeamOutlined, UploadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import dayjs from 'dayjs';
import { teacherApi } from '@/api/teacher.api';
import { WorkspaceDashboardSkeleton } from '@/components/skeletons/PageSkeletons';
import type { Task } from '@/types/domain';

const { Title, Text } = Typography;

export default function TeacherHome() {
  const nav = useNavigate();
  const taskPageQuery = useQuery({ queryKey: ['teacher-tasks'], queryFn: () => teacherApi.listTasks() });
  const coursesQuery = useQuery({ queryKey: ['teacher-courses'], queryFn: () => teacherApi.listCourses() });
  const reviewInboxQuery = useQuery({
    queryKey: ['teacher-review-inbox', 'summary'],
    queryFn: () => teacherApi.listReviewInbox({ page: 1, size: 1 }),
  });
  const taskPage = taskPageQuery.data;
  const courses = coursesQuery.data ?? [];
  const reviewInboxPage = reviewInboxQuery.data;
  const tasks = taskPage?.records || [];
  const pendingReview = reviewInboxPage?.total || 0;

  const pageLoadError = taskPageQuery.error || coursesQuery.error || reviewInboxQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void taskPageQuery.refetch(); void coursesQuery.refetch(); void reviewInboxQuery.refetch(); }} />;

  if (taskPageQuery.isLoading || coursesQuery.isLoading || reviewInboxQuery.isLoading) {
    return <WorkspaceDashboardSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 16, flexWrap: 'wrap', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>教师工作台</Title>
          <Text type="secondary">管理任务、进入课程空间，并维护课程资料供学生检索。</Text>
        </div>
        <Space wrap>
          <Button icon={<BookOutlined />} onClick={() => nav('/t/courses')}>课程空间</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => nav('/t/task/new')}>发布任务</Button>
        </Space>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 16, marginBottom: 24 }}>
        <KpiCard title="已分配课程" value={courses.length} icon={<BookOutlined />} />
        <KpiCard title="任务数" value={tasks.length} icon={<FileTextOutlined />} />
        <KpiCard title="待评阅" value={pendingReview} icon={<TeamOutlined />} />
        <KpiCard
          title="课程文档"
          value={courses.reduce((sum, course) => sum + (course.docCount || 0), 0)}
          icon={<UploadOutlined />}
        />
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(320px, 1fr))', gap: 20 }}>
        <Card title="最近任务" extra={<Button type="link" onClick={() => nav('/t/tasks')}>全部任务</Button>}>
          <Table<Task & { submissionsTotal: number; submissionsDone: number }>
            rowKey="id"
            pagination={false}
            dataSource={tasks}
            onRow={(record) => ({ onClick: () => nav(`/t/task/${record.id}`) })}
            columns={[
              {
                title: '任务',
                dataIndex: 'title',
                render: (_, record) => (
                  <div>
                    <div style={{ fontWeight: 600 }}>{record.title}</div>
                    <Space size={6}>
                      <Tag color="blue" bordered={false}>{record.courseName || '未关联课程'}</Tag>
                      <Text type="secondary" style={{ fontSize: 12 }}>
                        截止 {record.deadline ? dayjs(record.deadline).format('MM-DD HH:mm') : '-'}
                      </Text>
                    </Space>
                  </div>
                ),
              },
              {
                title: '进度',
                width: 220,
                render: (_, record) => {
                  const total = record.submissionsTotal || 0;
                  const done = record.submissionsDone || 0;
                  const percent = total === 0 ? 0 : Math.round((done / total) * 100);
                  return (
                    <Space style={{ width: '100%' }}>
                      <Progress percent={percent} size="small" style={{ width: 120 }} showInfo={false} />
                      <Text type="secondary" style={{ fontSize: 12 }}>{done}/{total}</Text>
                    </Space>
                  );
                },
              },
            ]}
          />
        </Card>

        <Card title="已分配课程">
          {courses.length === 0 ? (
            <Empty description="暂无分配课程" />
          ) : (
            <div style={{ display: 'grid', gap: 12 }}>
              {courses.slice(0, 5).map((course) => (
                <div
                  key={course.id}
                  style={{ border: '1px solid var(--border-soft)', borderRadius: 12, padding: 14, background: '#F8FAFC' }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
                    <div>
                      <div style={{ fontWeight: 600 }}>{course.name}</div>
                      <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{course.term || '当前学期'}</div>
                    </div>
                    <Button type="link" onClick={() => nav(`/t/courses/${course.id}`)}>进入</Button>
                  </div>
                  <Space size={16} style={{ marginTop: 10, fontSize: 12.5, color: 'var(--text-muted)' }}>
                    <span>{course.studentCount || 0} 名学生</span>
                    <span>{course.taskCount || 0} 个任务</span>
                    <span>{course.docCount || 0} 份文档</span>
                  </Space>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
    </div>
  );
}

function KpiCard(props: { title: string; value: number; icon: ReactNode }) {
  return (
    <Card>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
        <div>
          <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginBottom: 6 }}>{props.title}</div>
          <div style={{ fontSize: 28, fontWeight: 700 }}>{props.value}</div>
        </div>
        <div
          style={{
            width: 38,
            height: 38,
            borderRadius: 12,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            background: 'var(--primary-soft)',
            color: 'var(--primary)',
            fontSize: 18,
          }}
        >
          {props.icon}
        </div>
      </div>
    </Card>
  );
}
