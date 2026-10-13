import { App as AntdApp, Button, Space, Table, Tag, Typography, Upload } from 'antd';
import { UploadOutlined, DeleteOutlined } from '@ant-design/icons';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { teacherApi } from '@/api/teacher.api';
import type { KbDoc } from '@/types/domain';

const { Title, Text } = Typography;

export default function KnowledgeBase() {
  const qc = useQueryClient();
  const { message } = AntdApp.useApp();
  const { data = [] } = useQuery({ queryKey: ['kb-docs'], queryFn: () => teacherApi.listKbDocs() });

  const del = useMutation({
    mutationFn: (id: string) => teacherApi.deleteKbDoc(id),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['kb-docs'] });
      message.success('文档已删除');
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '删除失败');
    },
  });

  const upload = useMutation({
    mutationFn: (file: File) => teacherApi.uploadKbDoc(file),
    onSuccess: (_doc, file) => {
      qc.invalidateQueries({ queryKey: ['kb-docs'] });
      message.success(`已上传 ${file.name}`);
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '上传失败');
    },
  });

  return (
    <div>
      <Title level={3}>知识库</Title>
      <Text type="secondary">
        MVP 仅接受 UTF-8 TXT，≤ 5MB（§7.4.4）；上传后自动分段、建立 FULLTEXT 索引。
      </Text>
      <div style={{ margin: '16px 0' }}>
        <Upload
          accept=".txt,text/plain"
          beforeUpload={async (file) => {
            if (file.size > 5 * 1024 * 1024) {
              message.error('文件超过 5MB');
              return Upload.LIST_IGNORE;
            }
            try {
              await upload.mutateAsync(file);
            } catch {
              // 错误提示已由 mutation 统一展示
            }
            return Upload.LIST_IGNORE;
          }}
          showUploadList={false}
        >
          <Button icon={<UploadOutlined />} type="primary" loading={upload.isPending}>上传 TXT</Button>
        </Upload>
      </div>

      <Table<KbDoc>
        dataSource={data} rowKey="id"
        columns={[
          { title: '标题', dataIndex: 'title' },
          { title: '字符数', dataIndex: 'charCount', width: 120 },
          { title: '上传时间', dataIndex: 'uploadedAt', width: 160 },
          {
            title: '标签', dataIndex: 'tags', width: 220,
            render: (tags: string[]) => (
              <Space size={4} wrap>{tags?.map((t) => <Tag key={t} bordered={false}>{t}</Tag>)}</Space>
            ),
          },
          {
            title: '操作', width: 100,
            render: (_, r) => <Button danger size="small" icon={<DeleteOutlined />} onClick={() => del.mutate(r.id)} />,
          },
        ]}
      />
    </div>
  );
}
