import { useEffect, useMemo, useState } from 'react';
import { App as AntdApp, Button, Empty, Modal, Space, Spin, Tag, Typography } from 'antd';
import { CameraOutlined, HistoryOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import dayjs from 'dayjs';
import { studentApi } from '@/api/student.api';
import type { TiptapDoc } from '@/types/domain';

const { Paragraph, Text } = Typography;

interface VersionHistoryModalProps {
  open: boolean;
  submissionId: string;
  onClose: () => void;
}

export function VersionHistoryModal({
  open,
  submissionId,
  onClose,
}: VersionHistoryModalProps) {
  const { message } = AntdApp.useApp();
  const qc = useQueryClient();
  const [selectedVersionId, setSelectedVersionId] = useState<string>();
  const { data = [], isLoading } = useQuery({
    queryKey: ['versions', submissionId],
    queryFn: () => studentApi.listVersions(submissionId),
    enabled: open,
  });

  const selectedVersion = useMemo(
    () => data.find((item) => item.versionId === selectedVersionId) ?? data[0] ?? null,
    [data, selectedVersionId],
  );

  const { data: versionDetail, isLoading: isVersionDetailLoading } = useQuery({
    queryKey: ['version-detail', submissionId, selectedVersion?.versionId],
    queryFn: () => studentApi.getVersion(submissionId, selectedVersion!.versionId),
    enabled: open && !!selectedVersion?.versionId,
  });

  const snapshot = useMutation({
    mutationFn: () => studentApi.snapshot(submissionId),
    onSuccess: async (version) => {
      setSelectedVersionId(version.versionId);
      await qc.invalidateQueries({ queryKey: ['versions', submissionId] });
      message.success('已创建手动快照');
    },
  });

  useEffect(() => {
    if (!open) {
      return;
    }

    if (data.length === 0) {
      setSelectedVersionId(undefined);
      return;
    }

    setSelectedVersionId((current) =>
      current && data.some((item) => item.versionId === current) ? current : data[0].versionId,
    );
  }, [data, open]);

  const previewText = useMemo(
    () => extractVersionPreview(versionDetail?.contentJson),
    [versionDetail?.contentJson],
  );

  return (
    <Modal
      open={open}
      onCancel={onClose}
      footer={null}
      width={980}
      title={
        <Space size={10}>
          <HistoryOutlined style={{ color: 'var(--primary)' }} />
          <span>版本信息</span>
        </Space>
      }
    >
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <Text type="secondary">
          {isLoading ? '正在同步版本列表…' : `共 ${data.length} 个版本`}
        </Text>
        <Button
          icon={<CameraOutlined />}
          onClick={() => snapshot.mutate()}
          loading={snapshot.isPending}
        >
          创建手动快照
        </Button>
      </div>

      <div
        style={{
          display: 'grid',
          gridTemplateColumns: '320px minmax(0, 1fr)',
          gap: 16,
          minHeight: 460,
        }}
      >
        <div
          style={{
            border: '1px solid var(--border-soft)',
            borderRadius: 18,
            padding: 12,
            background: '#f8fafc',
          }}
        >
          {isLoading ? (
            <div style={{ display: 'flex', justifyContent: 'center', padding: '96px 0' }}>
              <Spin />
            </div>
          ) : data.length === 0 ? (
            <Empty description="当前还没有可查看的版本快照" />
          ) : (
            <div style={{ display: 'grid', gap: 10 }}>
              {data.map((version) => {
                const active = selectedVersion?.versionId === version.versionId;
                return (
                  <button
                    key={version.versionId}
                    type="button"
                    onClick={() => setSelectedVersionId(version.versionId)}
                    style={{
                      textAlign: 'left',
                      border: active ? '1px solid rgba(79,70,229,0.28)' : '1px solid transparent',
                      borderRadius: 14,
                      background: active ? 'rgba(79,70,229,0.08)' : 'white',
                      padding: '14px 14px 12px',
                      cursor: 'pointer',
                      transition: 'all 0.18s ease',
                    }}
                  >
                    <Space size={8} style={{ marginBottom: 8 }} wrap>
                      <Text strong>{formatVersionName(version.label)}</Text>
                      <Tag bordered={false} color={getVersionTagColor(version.label)}>
                        {getVersionTagLabel(version.label)}
                      </Tag>
                    </Space>
                    <div style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.7 }}>
                      <div>{dayjs(version.ts).format('MM-DD HH:mm:ss')}</div>
                      <div>{version.wordCount.toLocaleString()} 字</div>
                      <div>本次变更 {version.diffChars.toLocaleString()} 字</div>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        <div
          style={{
            border: '1px solid var(--border-soft)',
            borderRadius: 18,
            padding: 20,
            background: 'white',
          }}
        >
          {!selectedVersion ? (
            <Empty description="请选择一个版本查看详情" />
          ) : (
            <>
              <Space size={10} style={{ marginBottom: 14 }} wrap>
                <Text strong style={{ fontSize: 18 }}>
                  {formatVersionName(selectedVersion.label)}
                </Text>
                <Tag bordered={false} color={getVersionTagColor(selectedVersion.label)}>
                  {getVersionTagLabel(selectedVersion.label)}
                </Tag>
              </Space>

              <div
                style={{
                  display: 'grid',
                  gridTemplateColumns: 'repeat(3, minmax(0, 1fr))',
                  gap: 12,
                  marginBottom: 18,
                }}
              >
                <VersionMeta label="创建时间" value={dayjs(selectedVersion.ts).format('YYYY-MM-DD HH:mm:ss')} />
                <VersionMeta label="版本字数" value={`${selectedVersion.wordCount.toLocaleString()} 字`} />
                <VersionMeta label="本次变更" value={`${selectedVersion.diffChars.toLocaleString()} 字`} />
              </div>

              <div
                style={{
                  borderRadius: 16,
                  background: '#f8fafc',
                  border: '1px solid var(--border-soft)',
                  padding: 16,
                  minHeight: 280,
                }}
              >
                <Text
                  style={{
                    display: 'block',
                    fontSize: 12,
                    fontWeight: 600,
                    color: 'var(--text-muted)',
                    marginBottom: 10,
                    letterSpacing: 0.3,
                  }}
                >
                  正文预览
                </Text>

                {isVersionDetailLoading ? (
                  <div style={{ display: 'flex', justifyContent: 'center', padding: '80px 0' }}>
                    <Spin />
                  </div>
                ) : (
                  <Paragraph
                    style={{
                      marginBottom: 0,
                      whiteSpace: 'pre-wrap',
                      color: '#0f172a',
                      fontSize: 13.5,
                      lineHeight: 1.85,
                    }}
                  >
                    {previewText || '当前版本暂无可预览的正文内容。'}
                  </Paragraph>
                )}
              </div>
            </>
          )}
        </div>
      </div>
    </Modal>
  );
}

function VersionMeta({ label, value }: { label: string; value: string }) {
  return (
    <div
      style={{
        borderRadius: 14,
        background: '#f8fafc',
        border: '1px solid var(--border-soft)',
        padding: '12px 14px',
      }}
    >
      <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>{label}</div>
      <div style={{ fontSize: 14, fontWeight: 600, color: '#0f172a' }}>{value}</div>
    </div>
  );
}

function getVersionTagLabel(label?: string) {
  switch (label) {
    case 'MANUAL':
      return '手动快照';
    case 'SUBMIT':
      return '提交留档';
    default:
      return '自动保存';
  }
}

function getVersionTagColor(label?: string) {
  switch (label) {
    case 'MANUAL':
      return 'blue';
    case 'SUBMIT':
      return 'green';
    default:
      return 'default';
  }
}

function formatVersionName(label?: string) {
  switch (label) {
    case 'MANUAL':
      return '手动快照';
    case 'SUBMIT':
      return '提交版本';
    default:
      return '自动版本';
  }
}

function extractVersionPreview(doc?: TiptapDoc) {
  if (!doc) {
    return '';
  }

  const parts: string[] = [];
  collectNodeText(doc, parts);
  return parts.join('').replace(/\n{3,}/g, '\n\n').trim();
}

function collectNodeText(node: unknown, parts: string[]) {
  if (!node || typeof node !== 'object') {
    return;
  }

  const current = node as {
    type?: string;
    text?: string;
    content?: unknown[];
  };

  if (typeof current.text === 'string') {
    parts.push(current.text);
  }

  if (Array.isArray(current.content)) {
    current.content.forEach((child) => collectNodeText(child, parts));
  }

  if (['paragraph', 'heading', 'blockquote', 'listItem'].includes(current.type || '')) {
    parts.push('\n');
  }
}
