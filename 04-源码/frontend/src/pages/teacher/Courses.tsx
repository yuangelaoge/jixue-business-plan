import { DataLoadError } from '@/components/DataLoadError';
import type { ReactNode } from 'react';
import { useDeferredValue, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Input, Space, Tag, Typography } from 'antd';
import { BookOutlined, FileTextOutlined, TeamOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { teacherApi } from '@/api/teacher.api';
import { CardsPageSkeleton } from '@/components/skeletons/PageSkeletons';

const { Title, Text } = Typography;

export default function TeacherCoursesPage() {
  const nav = useNavigate();
  const [keyword, setKeyword] = useState('');
  const deferredKeyword = useDeferredValue(keyword);
  const { data = [], isLoading, error, refetch } = useQuery({
    queryKey: ['teacher-courses'],
    queryFn: () => teacherApi.listCourses(),
  });

  const filtered = useMemo(() => {
    const q = deferredKeyword.trim().toLowerCase();
    if (!q) {
      return data;
    }
    return data.filter((course) =>
      [course.name, course.term || ''].join(' ').toLowerCase().includes(q),
    );
  }, [data, deferredKeyword]);

  if (error) return <DataLoadError error={error} onRetry={() => { void refetch(); }} />;

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>课程空间</Title>
          <Text type="secondary">上传课程 TXT 资料、查看名单，并在已分配课程空间中发布任务。</Text>
        </div>
      </div>

      <Input.Search
        allowClear
        placeholder="筛选课程"
        style={{ maxWidth: 320, marginBottom: 20 }}
        value={keyword}
        onChange={(event) => setKeyword(event.target.value)}
      />

      {isLoading ? (
        <CardsPageSkeleton />
      ) : (
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: 16 }}>
          {filtered.map((course) => (
            <Card
              key={course.id}
              hoverable
              style={{ borderRadius: 16, height: '100%' }}
              onClick={() => nav(`/t/courses/${course.id}`)}
            >
              <div style={{ display: 'flex', flexDirection: 'column', height: '100%' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 16 }}>
                  <div>
                    <Title level={5} style={{ margin: 0 }}>{course.name}</Title>
                    <Text type="secondary">{course.term || '未设置学期'}</Text>
                  </div>
                  <Tag color="blue" bordered={false}>已分配</Tag>
                </div>

                <Space size={18} style={{ marginBottom: 20 }}>
                  <Metric icon={<TeamOutlined />} value={course.studentCount || 0} label="学生" />
                  <Metric icon={<FileTextOutlined />} value={course.taskCount || 0} label="任务" />
                  <Metric icon={<BookOutlined />} value={course.docCount || 0} label="文档" />
                </Space>

                <div style={{ marginTop: 'auto', display: 'flex', justifyContent: 'flex-end' }}>
                  <Button
                    type="primary"
                    style={{ minWidth: 132 }}
                    onClick={(event) => {
                      event.stopPropagation();
                      nav(`/t/courses/${course.id}`);
                    }}
                  >
                    进入课程空间
                  </Button>
                </div>
              </div>
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}

function Metric(props: { icon: ReactNode; value: number; label: string }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
      <div
        style={{
          width: 32,
          height: 32,
          borderRadius: 10,
          background: 'var(--primary-soft)',
          color: 'var(--primary)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        {props.icon}
      </div>
      <div>
        <div style={{ fontWeight: 600 }}>{props.value}</div>
        <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>{props.label}</div>
      </div>
    </div>
  );
}
