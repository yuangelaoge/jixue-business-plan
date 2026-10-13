import { DataLoadError } from '@/components/DataLoadError';
import type { ReactNode } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App as AntdApp, Button, Card, Descriptions, List, Space, Table, Tag, Typography, Upload } from 'antd';
import { ArrowLeftOutlined, DeleteOutlined, FileTextOutlined, PlusOutlined, UploadOutlined, UserOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { teacherApi } from '@/api/teacher.api';
import { DetailPageSkeleton } from '@/components/skeletons/PageSkeletons';

const { Title, Text } = Typography;

export default function TeacherCourseDetailPage() {
  const { courseId = '' } = useParams();
  const nav = useNavigate();
  const qc = useQueryClient();
  const { message } = AntdApp.useApp();

  const courseQuery = useQuery({
    queryKey: ['teacher-course', courseId],
    queryFn: () => teacherApi.getCourse(courseId),
    enabled: !!courseId,
  });
  const docsQuery = useQuery({
    queryKey: ['teacher-course-docs', courseId],
    queryFn: () => teacherApi.listCourseDocs(courseId),
    enabled: !!courseId,
  });
  const course = courseQuery.data;
  const docs = docsQuery.data ?? [];

  const uploadDoc = useMutation({
    mutationFn: (file: File) => teacherApi.uploadCourseDoc(courseId, file),
    onSuccess: () => {
      message.success('TXT 上传成功');
      qc.invalidateQueries({ queryKey: ['teacher-course-docs', courseId] });
      qc.invalidateQueries({ queryKey: ['teacher-course', courseId] });
      qc.invalidateQueries({ queryKey: ['teacher-courses'] });
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '上传失败');
    },
  });

  const deleteDoc = useMutation({
    mutationFn: (docId: string) => teacherApi.deleteCourseDoc(courseId, docId),
    onSuccess: () => {
      message.success('文档已删除');
      qc.invalidateQueries({ queryKey: ['teacher-course-docs', courseId] });
      qc.invalidateQueries({ queryKey: ['teacher-course', courseId] });
      qc.invalidateQueries({ queryKey: ['teacher-courses'] });
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '删除文档失败');
    },
  });

  const pageLoadError = courseQuery.error || docsQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void courseQuery.refetch(); void docsQuery.refetch(); }} />;

  if (courseQuery.isLoading || docsQuery.isLoading || !course) {
    return <DetailPageSkeleton />;
  }

  return (
    <div>
      <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => nav('/t/courses')} style={{ marginBottom: 8 }}>
        返回课程列表
      </Button>

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24 }}>
        <div>
          <Space size={8} style={{ marginBottom: 8 }}>
            <Tag color="blue" bordered={false}>{course.term || '当前学期'}</Tag>
            <Tag bordered={false}>{course.teacherName || '已分配教师'}</Tag>
          </Space>
          <Title level={3} style={{ margin: 0 }}>{course.name}</Title>
        </div>
        <Space>
          <Upload
            showUploadList={false}
            accept=".txt,text/plain"
            beforeUpload={async (file) => {
              try {
                await uploadDoc.mutateAsync(file);
              } catch {
                return Upload.LIST_IGNORE;
              }
              return Upload.LIST_IGNORE;
            }}
          >
            <Button icon={<UploadOutlined />} loading={uploadDoc.isPending}>上传 TXT</Button>
          </Upload>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => nav(`/t/task/new?courseId=${courseId}`)}>
            发布任务
          </Button>
        </Space>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: 16, marginBottom: 24 }}>
        <MiniCard icon={<UserOutlined />} title="学生" value={course.students.length} />
        <MiniCard icon={<FileTextOutlined />} title="任务" value={course.taskCount || course.tasks.length} />
        <MiniCard icon={<UploadOutlined />} title="文档" value={course.docCount || docs.length} />
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: '1.2fr 0.8fr', gap: 20, marginBottom: 24 }}>
        <Card title="课程文档" extra={<Text type="secondary">{docs.length} 个文件</Text>}>
          <Table
            rowKey="id"
            pagination={false}
            dataSource={docs}
            columns={[
              { title: '标题', dataIndex: 'title' },
              { title: '字数', dataIndex: 'charCount', width: 120 },
              { title: '上传时间', dataIndex: 'uploadedAt', width: 220 },
              {
                title: '操作',
                width: 90,
                render: (_, record) => (
                  <Button
                    danger
                    type="text"
                    icon={<DeleteOutlined />}
                    onClick={() => deleteDoc.mutate(record.id)}
                    loading={deleteDoc.isPending}
                  />
                ),
              },
            ]}
          />
        </Card>

        <Card title="名单">
          <Descriptions column={1} size="small" style={{ marginBottom: 12 }}>
            <Descriptions.Item label="教师">{course.teacherName || '-'}</Descriptions.Item>
            <Descriptions.Item label="学期">{course.term || '-'}</Descriptions.Item>
          </Descriptions>
          <List
            dataSource={course.students}
            renderItem={(student) => (
              <List.Item>
                <List.Item.Meta
                  avatar={<UserOutlined />}
                  title={student.name}
                  description={student.account}
                />
              </List.Item>
            )}
          />
        </Card>
      </div>

      <Card title="课程任务" extra={<Button type="link" onClick={() => nav('/t/tasks')}>全部任务</Button>}>
        <Table
          rowKey="id"
          pagination={false}
          dataSource={course.tasks}
          onRow={(record) => ({
            onClick: () => nav(`/t/task/${record.id}`),
          })}
          columns={[
            { title: '任务', dataIndex: 'title' },
            { title: '状态', dataIndex: 'status', width: 140, render: (value: string | null) => value || '-' },
            { title: '截止时间', dataIndex: 'deadline', width: 220, render: (value: string | null) => value || '-' },
            { title: '已提交', dataIndex: 'submissionsDone', width: 120, render: (value: number | undefined, record) => `${value || 0}/${record.submissionsTotal || 0}` },
          ]}
        />
      </Card>
    </div>
  );
}

function MiniCard(props: { icon: ReactNode; title: string; value: number }) {
  return (
    <Card>
      <Space align="start">
        <div
          style={{
            width: 40,
            height: 40,
            borderRadius: 12,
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
          <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>{props.title}</div>
          <div style={{ fontSize: 26, fontWeight: 700 }}>{props.value}</div>
        </div>
      </Space>
    </Card>
  );
}
