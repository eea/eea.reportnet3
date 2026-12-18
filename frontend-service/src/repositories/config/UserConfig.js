export const UserConfig = {
  getConfiguration: '/user/getAttributes',
  getUserInfo: '/user/getUserByUserId',
  login: '/user/generateTokenByCode?code={:code}',
  logout: '/user/logout',
  oldLogin: '/user/generateToken',
  refreshToken: '/user/refreshToken',
  updateConfiguration: '/user/updateAttributes'
};
