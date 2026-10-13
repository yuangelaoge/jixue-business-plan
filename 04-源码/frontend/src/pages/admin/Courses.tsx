import { DataLoadError } from '@/components/DataLoadError';
import { useDeferredValue, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntdApp,
  Button,
  Drawer,
  Form,
  Input,
  Select,
  Space,
  Table,
  Typography,
} from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { adminApi } from '@/api/admin.api';
import { TablePageSkeleton } from '@/components/skeletons/PageSkeletons';
import { Role } from '@/types/enums';

const { Title, Text } = Typography;

export default function AdminCoursesPage() {
  const [keyword, setKeyword] = useState('');
  const deferredKeyword = useDeferredValue(keyword);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form] = Form.useForm();
  const qc = useQueryClient();
  const { message } = AntdApp.useApp();

  const coursesQuery = useQuery({
    queryKey: ['admin-courses'],
    queryFn: () => adminApi.listCourses(),
  });
  const teachersQuery = useQuery({
    queryKey: ['admin-users', 'course-form', Role.TEACHER],
    queryFn: () => adminApi.listUsers({ role: Role.TEACHER }),
  });
  const studentsQuery = useQuery({
    queryKey: ['admin-users', 'course-form', Role.STUDENT],
    queryFn: () => adminApi.listUsers({ role: Role.STUDENT }),
  });
  const { data: editingCourse } = useQuery({
    queryKey: ['admin-course', editingId],
    queryFn: () => adminApi.getCourse(editingId!),
    enabled: drawerOpen && !!editingId,
  });
  const courses = coursesQuery.data;
  const teachers = teachersQuery.data;
  const students = studentsQuery.data;

  useEffect(() => {
    if (!drawerOpen) {
      return;
    }
    if (editingId && editingCourse) {
      form.setFieldsValue({
        name: editingCourse.name,
        term: editingCourse.term || '',
        teacherId: editingCourse.teacherId || undefined,
        studentIds: editingCourse.studentIds || [],
      });
      return;
    }
    if (!editingId) {
      form.resetFields();
    }
  }, [drawerOpen, editingCourse, editingId, form]);

  const saveCourse = useMutation({
    mutationFn: (values: { name: string; term?: string; teacherId: string; studentIds: string[] }) =>
      editingId ? adminApi.updateCourse(editingId, values) : adminApi.createCourse(values),
    onSuccess: () => {
      message.success(editingId ? '课程已更新' : '课程已创建');
      setDrawerOpen(false);
      setEditingId(null);
      form.resetFields();
      qc.invalidateQueries({ queryKey: ['admin-courses'] });
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '保存课程失败');
    },
  });

  const filteredCourses = useMemo(() => {
    const list = courses?.records || [];
    const q = deferredKeyword.trim().toLowerCase();
    if (!q) {
      return list;
    }
    return list.filter((course) =>
      [course.name, course.term || '', course.teacherName || '']
        .join(' ')
        .toLowerCase()
        .includes(q),
    );
  }, [courses?.records, deferredKeyword]);

  const teacherOptions = (teachers?.records || []).map((teacher) => ({
    label: `${teacher.name} (${teacher.account})`,
    value: teacher.id,
  }));
  const studentOptions = (students?.records || []).map((student) => ({
    label: `${student.name} (${student.account})`,
    value: student.id,
  }));

  const pageLoadError = coursesQuery.error || teachersQuery.error || studentsQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void coursesQuery.refetch(); void teachersQuery.refetch(); void studentsQuery.refetch(); }} />;

  if (coursesQuery.isLoading || teachersQuery.isLoading || studentsQuery.isLoading) {
    return <TablePageSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>课程管理</Title>
          <Text type="secondary">可一次性为课程分配 1 名教师和多名已有学生。</Text>
        </div>
        <Button
          type="primary"
          icon={<PlusOutlined />}
          onClick={() => {
            setEditingId(null);
            setDrawerOpen(true);
          }}
        >
          新建课程
        </Button>
      </div>

      <div style={{ marginBottom: 16 }}>
        <Input.Search
          allowClear
          placeholder="按课程名、学期或教师筛选"
          style={{ maxWidth: 360 }}
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
        />
      </div>

      <Table
        rowKey="id"
        loading={false}
        dataSource={filteredCourses}
        pagination={false}
        columns={[
          { title: '课程', dataIndex: 'name' },
          { title: '学期', dataIndex: 'term', render: (value: string | null) => value || '-' },
          { title: '教师', dataIndex: 'teacherName', render: (value: string) => value || '-' },
          { title: '学生数', dataIndex: 'studentCount', width: 120 },
          {
            title: '操作',
            width: 120,
            render: (_, record) => (
              <Button
                type="link"
                onClick={() => {
                  setEditingId(record.id);
                  setDrawerOpen(true);
                }}
              >
                编辑
              </Button>
            ),
          },
        ]}
      />

      <Drawer
        open={drawerOpen}
        title={editingId ? '编辑课程' : '新建课程'}
        width={520}
        onClose={() => {
          setDrawerOpen(false);
          setEditingId(null);
          form.resetFields();
        }}
        extra={
          <Space>
            <Button
              onClick={() => {
                setDrawerOpen(false);
                setEditingId(null);
                form.resetFields();
              }}
            >
              取消
            </Button>
            <Button type="primary" loading={saveCourse.isPending} onClick={() => form.submit()}>
              保存
            </Button>
          </Space>
        }
      >
        <Form
          form={form}
          layout="vertical"
          onFinish={(values) => saveCourse.mutate({ ...values, studentIds: values.studentIds || [] })}
        >
          <Form.Item name="name" label="课程名称" rules={[{ required: true, message: '请输入课程名称' }]}>
            <Input placeholder="课程名称" />
          </Form.Item>
          <Form.Item name="term" label="学期">
            <Input placeholder="2026 春季" />
          </Form.Item>
          <Form.Item name="teacherId" label="授课教师" rules={[{ required: true, message: '请选择 1 名教师' }]}>
            <Select
              showSearch
              options={teacherOptions}
              placeholder="请选择 1 名教师"
              optionFilterProp="label"
            />
          </Form.Item>
          <Form.Item name="studentIds" label="学生名单">
            <Select
              mode="multiple"
              showSearch
              options={studentOptions}
              placeholder="请选择已有学生"
              optionFilterProp="label"
              maxTagCount="responsive"
            />
          </Form.Item>
        </Form>
      </Drawer>
    </div>
  );
}
