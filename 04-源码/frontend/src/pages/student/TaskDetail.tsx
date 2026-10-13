import type { KeyboardEvent } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useNavigate, useParams } from 'react-router-dom';
import { Alert, App as AntdApp, Button, Descriptions, Space, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, EditOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { studentApi } from '@/api/student.api';
import { DetailPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { AI_SCENE_LABEL } from '@/constants/copy';
import { buildPasteRuleDescription, resolveClipboardRules } from '@/utils/clipboardRules';
import { buildClosedTaskMessage, isTaskClosed } from '@/utils/taskAccess';

const { Paragraph, Text, Title } = Typography;

export default function TaskDetail() {
  const { taskId = '' } = useParams();
  const nav = useNavigate();
  const { modal, message } = AntdApp.useApp();
  const { data: task, error, refetch } = useQuery({
    queryKey: ['student-task', taskId],
    queryFn: () => studentApi.getTask(taskId),
    enabled: !!taskId,
  });

  const start = useMutation({
    mutationFn: () => studentApi.startTask(taskId),
    onSuccess: (submission) => nav(`/s/writing/${submission.id}`),
    onError: (error: Error) => message.error(error.message || '开始写作失败，请重试'),
  });

  if (error) return <Alert type="error" showIcon message="任务加载失败" description={error.message} action={<Button onClick={() => void refetch()}>重试</Button>} />;

  if (!task) {
    return <DetailPageSkeleton />;
  }

  const taskClosed = isTaskClosed(task.deadline);
  const clipboardRules = resolveClipboardRules(task);
  const disabledButtonStyle = taskClosed
    ? {
        background: 'var(--button-disabled-bg)',
        borderColor: 'var(--button-disabled-border)',
        color: '#FFFFFF',
        boxShadow: 'none',
        opacity: 1,
      }
    : undefined;

  const showClosedTaskReminder = () => {
    modal.warning({
      title: '任务已关闭',
      content: buildClosedTaskMessage(task.title, task.deadline),
      okText: '我知道了',
      centered: true,
    });
  };

  const handleStart = () => {
    if (taskClosed) {
      showClosedTaskReminder();
      return;
    }
    start.mutate();
  };

  const handleClosedButtonKeyDown = (event: KeyboardEvent<HTMLSpanElement>) => {
    if (!taskClosed) return;
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    showClosedTaskReminder();
  };

  return (
    <div style={{ maxWidth: 900, margin: '0 auto' }}>
      <Button icon={<ArrowLeftOutlined />} type="text" onClick={() => nav('/s')}>
        返回
      </Button>

      <div className="jx-card" style={{ marginTop: 12 }}>
        <Space size={8} style={{ marginBottom: 8 }}>
          <Tag color="purple" bordered={false}>
            {task.courseName}
          </Tag>
          <Text type="secondary">截止 {dayjs(task.deadline).format('YYYY-MM-DD HH:mm')}</Text>
        </Space>

        <Title level={3} style={{ margin: '0 0 16px' }}>
          {task.title}
        </Title>

        <Descriptions column={2} size="small" bordered>
          <Descriptions.Item label="字数区间">
            {task.wordMin} - {task.wordMax} 字
          </Descriptions.Item>
          <Descriptions.Item label="是否可跳过声明">
            {task.allowNoDeclaration ? '允许' : '必须填写声明'}
          </Descriptions.Item>
          <Descriptions.Item label="允许 AI 场景" span={2}>
            <Space size={4} wrap>
              {task.allowedAiScenes.map((scene) => (
                <Tag key={scene} color="blue" bordered={false}>
                  {AI_SCENE_LABEL[scene]}
                </Tag>
              ))}
            </Space>
          </Descriptions.Item>
        </Descriptions>

        <Title level={5} style={{ marginTop: 24 }}>
          任务说明
        </Title>
        <Paragraph style={{ whiteSpace: 'pre-wrap', color: '#334155' }}>{task.description}</Paragraph>

        <Alert
          style={{ marginTop: 16 }}
          type="info"
          showIcon
          message="规则提示"
          description={buildPasteRuleDescription(clipboardRules)}
        />

        {taskClosed ? (
          <Alert
            style={{ marginTop: 16 }}
            type="warning"
            showIcon
            message="任务已关闭"
            description={buildClosedTaskMessage(task.title, task.deadline)}
          />
        ) : null}

        <div style={{ marginTop: 24, textAlign: 'center' }}>
          <span
            role={taskClosed ? 'button' : undefined}
            tabIndex={taskClosed ? 0 : -1}
            aria-label={taskClosed ? '查看任务关闭提醒' : undefined}
            onClick={taskClosed ? showClosedTaskReminder : undefined}
            onKeyDown={handleClosedButtonKeyDown}
            style={{ display: 'inline-flex', cursor: taskClosed ? 'not-allowed' : 'pointer' }}
          >
            <Button
              type="primary"
              size="large"
              icon={<EditOutlined />}
              onClick={handleStart}
              loading={start.isPending}
              disabled={taskClosed}
              style={disabledButtonStyle}
            >
              开始 / 继续写作
            </Button>
          </span>
        </div>
      </div>
    </div>
  );
}
