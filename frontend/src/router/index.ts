import { createRouter, createWebHistory } from 'vue-router'
import { getAccessToken, clearSession } from '@/api/session'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true }
    },
    {
      path: '/',
      component: () => import('@/layouts/AppLayout.vue'),
      children: [
        { path: '', redirect: '/profile' },
        {
          path: 'profile',
          name: 'profile',
          component: () => import('@/views/ProfileView.vue'),
          meta: { perm: 'org:read' }
        },
        {
          path: 'org/departments',
          name: 'departments',
          component: () => import('@/views/DepartmentsView.vue'),
          meta: { perm: 'org:manage' }
        },
        {
          path: 'org/users',
          name: 'users',
          component: () => import('@/views/UsersView.vue'),
          meta: { perm: 'org:manage' }
        },
        {
          path: 'org/roles',
          name: 'roles',
          component: () => import('@/views/RolesView.vue'),
          meta: { perm: 'org:manage' }
        },
        {
          path: 'approvals',
          name: 'approvals',
          component: () => import('@/views/ApprovalsView.vue'),
          meta: { perm: 'approval:read' }
        },
        {
          path: 'worksheets',
          name: 'worksheets',
          component: () => import('@/views/WorksheetsView.vue'),
          meta: { perm: 'worksheet:read' }
        },
        {
          path: 'billing/quotations',
          name: 'quotations',
          component: () => import('@/views/QuotationsView.vue'),
          meta: { perm: 'quotation:read' }
        },
        {
          path: 'billing/invoices',
          name: 'invoices',
          component: () => import('@/views/InvoicesView.vue'),
          meta: { perm: 'invoice:read' }
        }
      ]
    },
    {
      // 移动端独立布局（手機填寫施工單 / 待辦）
      path: '/m',
      component: () => import('@/layouts/MobileLayout.vue'),
      children: [
        { path: '', redirect: '/m/tasks' },
        {
          path: 'tasks',
          name: 'mobile-tasks',
          component: () => import('@/views/mobile/MobileTasksView.vue'),
          meta: { perm: 'worksheet:read' }
        },
        {
          path: 'worksheet/:assignmentId',
          name: 'mobile-worksheet',
          component: () => import('@/views/mobile/MobileWorksheetView.vue'),
          meta: { perm: 'worksheet:read' }
        },
        {
          path: 'approvals',
          name: 'mobile-approvals',
          component: () => import('@/views/mobile/MobileApprovalsView.vue'),
          meta: { perm: 'approval:read' }
        }
      ]
    },
    { path: '/403', name: 'forbidden', component: () => import('@/views/ForbiddenView.vue') },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue') }
  ]
})

router.beforeEach(async (to) => {
  if (to.meta.public) {
    return true
  }
  if (!getAccessToken()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  const auth = useAuthStore()
  if (!auth.user) {
    try {
      await auth.loadMe()
    } catch {
      clearSession()
      return { path: '/login', query: { redirect: to.fullPath } }
    }
  }
  const perm = to.meta.perm as string | undefined
  if (perm && !auth.hasPermission(perm)) {
    return { path: '/403' }
  }
  return true
})

export default router
