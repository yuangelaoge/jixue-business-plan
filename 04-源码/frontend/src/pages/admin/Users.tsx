import { DataLoadError } from '@/components/DataLoadError';
import { useDeferredValue, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App as AntdApp, Button, Form, Input, Modal, Segmented, Table, Typography } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { adminApi } from '@/api/admin.api';
import { TablePageSkeleton } from '@/components/skeletons/PageSkeletons';
import { Role } from '@/types/enums';

const { Title, Text } = Typography;

type ManagedRole = typeof Role.TEACHER | typeof Role.STUDENT;

export default function AdminUsersPage() {
  const [role, setRole] = useState<ManagedRole>(Role.TEACHER);
  const [keyword, setKeyword] = useState('');
  const deferredKeyword = useDeferredValue(keyword);
  const [open, setOpen] = useState(false);
  const [form] = Form.useForm();
  const qc = useQueryClient();
  const { message, modal } = AntdApp.useApp();

  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['admin-users', role, deferredKeyword],
    queryFn: () => adminApi.listUsers({ role, keyword: deferredKeyword }),
  });

  const createUser = useMutation({
    mutationFn: (values: { account: string; name: string; password: string }) =>
      adminApi.createUser({ ...values, role }),
    onSuccess: () => {
      message.success('账号已创建');
      setOpen(false);
      form.resetFields();
      qc.invalidateQueries({ queryKey: ['admin-users'] });
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '创建账号失败');
    },
  });

  const deleteUser = useMutation({
    mutationFn: (user: { id: string; role: ManagedRole }) => adminApi.deleteUser(user.id),
    onSuccess: (_, user) => {
      message.success(user.role === Role.TEACHER ? '老师已删除' : '学生已删除');
      qc.invalidateQueries({ queryKey: ['admin-users'] });
      qc.invalidateQueries({ queryKey: ['admin-courses'] });
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '删除账号失败');
    },
  });

  const title = useMemo(() => (role === Role.TEACHER ? '教师管理' : '学生管理'), [role]);

  if (error) return <DataLoadError error={error} onRetry={() => { void refetch(); }} />;

  if (isLoading) {
    return <TablePageSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>{title}</Title>
          <Text type="secondary">当前版本支持新增、查看和删除老师/学生账号。</Text>
        </div>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setOpen(true)}>
          新增{role === Role.TEACHER ? '老师' : '学生'}
        </Button>
      </div>

      <div style={{ display: 'flex', gap: 12, marginBottom: 16 }}>
        <Segmented
          value={role}
          onChange={(value) => setRole(value as ManagedRole)}
          options={[
            { value: Role.TEACHER, label: '老师' },
            { value: Role.STUDENT, label: '学生' },
          ]}
        />
        <Input.Search
          allowClear
          placeholder="按姓名或账号搜索"
          style={{ maxWidth: 320 }}
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
        />
      </div>

      <Table
        rowKey="id"
        loading={false}
        dataSource={data?.records || []}
        pagination={false}
        columns={[
          { title: '姓名', dataIndex: 'name' },
          { title: '账号', dataIndex: 'account' },
          { title: '角色', dataIndex: 'role', width: 120 },
          { title: '创建时间', dataIndex: 'createdAt', render: (value: string | null) => value || '-', width: 220 },
          {
            title: '操作',
            width: 120,
            render: (_, record) => (
              <Button
                danger
                type="link"
                onClick={() => {
                  modal.confirm({
                    title: `确认删除${record.role === Role.TEACHER ? '该老师' : '该学生'}吗？`,
                    content:
                      record.role === Role.STUDENT
                        ? '删除后无法恢复，该学生的选课关系和提交记录会一并清理。'
                        : '删除后无法恢复。若老师仍绑定课程，系统会阻止本次删除。',
                    okText: '删除',
                    cancelText: '取消',
                    okButtonProps: { danger: true },
                    onOk: () => deleteUser.mutateAsync({ id: record.id, role: record.role as ManagedRole }),
                  });
                }}
              >
                删除
              </Button>
            ),
          },
        ]}
      />

      <Modal
        open={open}
        title={`新建${role === Role.TEACHER ? '老师' : '学生'}账号`}
        onCancel={() => {
          setOpen(false);
          form.resetFields();
        }}
        onOk={() => form.submit()}
        confirmLoading={createUser.isPending}
        destroyOnClose
      >
        <Form
          form={form}
          layout="vertical"
          onFinish={(values) => createUser.mutate(values)}
        >
          <Form.Item name="name" label="姓名" rules={[{ required: true, message: '请输入显示姓名' }]}>
            <Input placeholder="显示姓名" />
          </Form.Item>
          <Form.Item name="account" label="账号" rules={[{ required: true, message: '请输入登录账号' }]}>
            <Input placeholder="登录账号" />
          </Form.Item>
          <Form.Item name="password" label="密码" rules={[{ required: true, message: '请输入密码' }]}>
            <Input.Password placeholder="密码" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
