import {
  ArrowRightOutlined,
  ArrowUpOutlined,
  KeyOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { useMutation } from '@tanstack/react-query';
import { App as AntdApp, Button, Checkbox, Form, Input, Segmented } from 'antd';
import { useEffect, useRef, useState, type PointerEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { authApi } from '@/api/auth.api';
import { APP, LOGIN } from '@/constants/copy';
import { BrandMark } from '@/components/brand/BrandMark';
import { queryClient } from '@/lib/queryClient';
import { useAuthStore } from '@/store/auth.store';
import { Role } from '@/types/enums';
import './login.css';

const ROLE_ACTIONS: Record<Role, string> = {
  [Role.STUDENT]: '进入写作空间',
  [Role.TEACHER]: '进入教学空间',
  [Role.ADMIN]: '进入管理空间',
};

const DEFAULT_CREDENTIALS: Record<string, { account: string; password: string }> = {
  [Role.ADMIN]: {
    account: import.meta.env.VITE_BOOTSTRAP_ADMIN_ACCOUNT || 'Admin',
    password: '',
  },
  [Role.TEACHER]: {
    account: '',
    password: '',
  },
  [Role.STUDENT]: {
    account: '',
    password: '',
  },
};

type LoginFormValues = {
  account: string;
  password: string;
  remember?: boolean;
};

function normalizeLoginErrorMessage(error: Error) {
  const message = error.message?.trim();
  if (!message) {
    return '登录失败，请稍后重试';
  }

  const exactMap: Record<string, string> = {
    '账号和密码不能为空': '账号和密码不能为空',
    '账号或密码错误': '账号或密码错误',
    '账号已被禁用': '账号已被禁用，请联系管理员',
    '当前账号与所选角色不匹配': '当前账号与所选角色不匹配',
    '未登录': '请先登录',
    '登录失败，请稍后重试': '登录失败，请稍后重试',
  };

  if (exactMap[message]) {
    return exactMap[message];
  }

  const lower = message.toLowerCase();
  if (
    lower.includes('account or password is incorrect') ||
    lower.includes('bad credentials') ||
    lower.includes('invalid credentials')
  ) {
    return '账号或密码错误';
  }
  if (lower.includes('role does not match account')) {
    return '当前账号与所选角色不匹配';
  }
  if (lower.includes('account is disabled')) {
    return '账号已被禁用，请联系管理员';
  }
  if (lower.includes('account and password are required')) {
    return '账号和密码不能为空';
  }
  if (lower.includes('network error')) {
    return '网络连接失败，请确认前后端服务都已启动';
  }
  if (lower.includes('login failed')) {
    return '登录失败，请稍后重试';
  }

  return message;
}

function homeByRole(role: string) {
  switch (role) {
    case Role.ADMIN:
      return '/a';
    case Role.TEACHER:
      return '/t';
    default:
      return '/s';
  }
}

export default function Login() {
  const [role, setRole] = useState<Role>(Role.STUDENT);
  const [form] = Form.useForm<LoginFormValues>();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const setTokens = useAuthStore((s) => s.setTokens);
  const setUser = useAuthStore((s) => s.setUser);

  useEffect(() => {
    form.resetFields();
    form.setFieldsValue({
      account: DEFAULT_CREDENTIALS[role].account,
      password: DEFAULT_CREDENTIALS[role].password,
      remember: false,
    });
  }, [form, role]);


  const login = useMutation({
    mutationFn: authApi.login,
    onSuccess: (resp) => {
      queryClient.clear();
      setTokens(resp.token, resp.refreshToken, form.getFieldValue('remember'));
      setUser(resp.user);
      message.success('登录成功');
      nav(homeByRole(resp.user.role), { replace: true });
    },
    onError: (e: Error) => {
      message.error(normalizeLoginErrorMessage(e));
    },
  });

  return (
    <div className="jx-login">
      <section className="jx-login__brand-panel" aria-label="迹学 · 写作的每一步，都有意义">
        <header className="jx-login__brand-header">
          <BrandMark inverse />
        </header>

        <div className="jx-login__brand-body">
          <h1 className="jx-login__headline">
            <span>让思考，</span>
            <span>有迹<span className="jx-login__headline-accent">可循。</span></span>
          </h1>
          <p className="jx-login__manifesto">从灵感的第一笔，到表达的每一步。</p>
          <WritingTrajectory />
        </div>

        <footer className="jx-login__process" aria-label="写作过程">
          <div><span>01 /</span><strong>自由书写</strong></div>
          <div><span>02 /</span><strong>留下轨迹</strong></div>
          <div><span>03 /</span><strong>看见成长</strong></div>
        </footer>
      </section>

      <section className="jx-login__entry-panel" aria-labelledby="login-title">
        <div className="jx-login__card">
          <h2 id="login-title" className="jx-login__card-title">欢迎回来<span>。</span></h2>

          <Segmented
            className="jx-login__role-switch"
            options={[
              { value: Role.STUDENT, label: LOGIN.roleTabs.STUDENT },
              { value: Role.TEACHER, label: LOGIN.roleTabs.TEACHER },
              { value: Role.ADMIN, label: LOGIN.roleTabs.ADMIN },
            ]}
            value={role}
            onChange={(value) => setRole(value as Role)}
            block
            aria-label="登录身份"
          />

          <Form
            className="jx-login__form"
            form={form}
            layout="vertical"
            requiredMark={false}
            onFinish={(values) => login.mutate({ account: values.account, password: values.password, role })}
          >
            <Form.Item
              className="jx-login__form-item"
              label={LOGIN.accountLabel[role]}
              name="account"
              rules={[{ required: true, message: `请输入${LOGIN.accountLabel[role]}` }]}
            >
              <Input
                className="jx-login__input"
                size="large"
                prefix={<UserOutlined />}
                placeholder={`请输入${LOGIN.accountLabel[role]}`}
                autoComplete="username"
              />
            </Form.Item>

            <Form.Item
              className="jx-login__form-item"
              label={LOGIN.passwordLabel}
              name="password"
              rules={[{ required: true, message: '请输入密码' }]}
            >
              <Input.Password
                className="jx-login__input"
                size="large"
                prefix={<KeyOutlined />}
                placeholder="请输入密码"
                autoComplete="current-password"
              />
            </Form.Item>

            <div className="jx-login__form-meta">
              <Form.Item name="remember" valuePropName="checked" noStyle>
                <Checkbox>{LOGIN.remember}</Checkbox>
              </Form.Item>
              <button
                type="button"
                className="jx-login__forgot"
                onClick={() => message.info('请联系管理员重置密码')}
              >
                {LOGIN.forgot}
              </button>
            </div>

            <Button
              className="jx-login__submit"
              type="primary"
              size="large"
              htmlType="submit"
              loading={login.isPending}
              block
            >
              <span>{ROLE_ACTIONS[role]}</span><ArrowRightOutlined />
            </Button>
          </Form>
        </div>

        <footer className="jx-login__footer">
          <span>© 2026 {APP.name}</span>
        </footer>
      </section>
    </div>
  );
}

function WritingTrajectory() {
  const artRef = useRef<HTMLDivElement>(null);

  const move = (event: PointerEvent<HTMLDivElement>) => {
    if (!artRef.current || event.pointerType !== 'mouse' || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const rect = event.currentTarget.getBoundingClientRect();
    const x = (event.clientX - rect.left) / rect.width - 0.5;
    const y = (event.clientY - rect.top) / rect.height - 0.5;
    artRef.current.style.setProperty('--art-x', `${x * 16}px`);
    artRef.current.style.setProperty('--art-y', `${y * 10}px`);
  };

  const reset = () => {
    artRef.current?.style.setProperty('--art-x', '0px');
    artRef.current?.style.setProperty('--art-y', '0px');
  };

  return (
    <div className="jx-login__trajectory" ref={artRef} onPointerMove={move} onPointerLeave={reset} aria-hidden="true">
      <svg className="jx-login__trajectory-svg" viewBox="0 0 620 320" fill="none">
        <defs>
          <pattern id="login-dot-grid" width="24" height="24" patternUnits="userSpaceOnUse">
            <circle cx="1" cy="1" r="0.7" fill="#D7FF64" fillOpacity="0.19" />
          </pattern>
          <linearGradient id="login-trajectory-fade" x1="25" y1="120" x2="595" y2="205" gradientUnits="userSpaceOnUse">
            <stop stopColor="#D7FF64" stopOpacity="0.08" />
            <stop offset="0.48" stopColor="#D7FF64" stopOpacity="0.8" />
            <stop offset="1" stopColor="#D7FF64" stopOpacity="0.18" />
          </linearGradient>
        </defs>
        <rect width="620" height="320" fill="url(#login-dot-grid)" />
        <g stroke="#D7FF64" strokeOpacity="0.1">
          <path d="M22 56H598M22 268H598M98 20V304M518 20V304" />
          <circle className="jx-login__trajectory-orbit" cx="282" cy="157" r="124" strokeDasharray="2 6" />
          <ellipse cx="282" cy="157" rx="188" ry="72" transform="rotate(-28 282 157)" />
        </g>
        <g className="jx-login__trajectory-ribbons" stroke="url(#login-trajectory-fade)" strokeWidth="1">
          <path pathLength="100" d="M0 209C78 209 58 73 179 99S269 270 363 196 509 104 620 143" />
          <path pathLength="100" d="M0 221C90 221 75 75 186 108S278 271 370 204 518 118 620 154" />
          <path pathLength="100" d="M0 233C100 233 89 79 193 117S287 272 377 212 531 132 620 166" />
          <path pathLength="100" d="M0 245C110 245 103 83 200 126S296 273 384 220 544 146 620 178" />
          <path pathLength="100" d="M0 257C120 257 117 87 207 135S305 274 391 228 557 160 620 190" />
        </g>
        <path className="jx-login__trajectory-flow" d="M15 209C92 209 79 61 201 99S272 254 369 179 511 74 603 108" stroke="#D7FF64" strokeWidth="2" />
        <circle cx="99" cy="142" r="4" fill="#D7FF64" />
        <circle cx="369" cy="179" r="5" fill="#D7FF64" />
        <circle className="jx-login__trajectory-pulse" cx="369" cy="179" r="11" stroke="#D7FF64" strokeOpacity="0.5" />
        <path d="M18 44V32H30M590 32H602V44M18 277V289H30M590 289H602V277" stroke="#869A82" strokeWidth="1" />
        <path d="M105 138L128 119H161M373 175L398 151H440" stroke="#D7FF64" strokeOpacity="0.5" />
      </svg>
      <div className="jx-login__trajectory-glyph">迹</div>
      <div className="jx-login__trajectory-tag"><span />每一笔，都算数</div>
      <div className="jx-login__draft">
        <div className="jx-login__draft-top"><span>随手记</span><ArrowUpOutlined /></div>
        <p>好的表达，始于<br />一个真实的想法<span className="jx-login__cursor" />。</p>
        <div className="jx-login__draft-rule" /><div className="jx-login__draft-rule jx-login__draft-rule--short" />
      </div>
    </div>
  );
}
